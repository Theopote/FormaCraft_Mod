import unittest
from copy import deepcopy
from app.services.building_contract import apply_building_contract
from app.services.chinese_material_contract import apply_chinese_material_contract


class ChineseMaterialContractTest(unittest.TestCase):
    def hall(self):
        return {'components': [{'component_type': 'STRUCTURE',
                                'params': {'typology_id': 'tailiang_timber_hall', 'component_id': 'hall'}}]}

    def test_explicit_hall_prompt_and_parameter_round_trip(self):
        from app.models.request import BuildRequest, PlayerInfo, Vec3i, WorldContext
        from app.services.prompt_assembly import resolve_llm_plan_prompts
        from app.services.typology_registry import get_typology
        def system(text):
            req=BuildRequest(player=PlayerInfo(name="p",pos=Vec3i(x=0,y=64,z=0),facing="SOUTH"),
                             world=WorldContext(dimension="minecraft:overworld"),userMessage=text,requestText="")
            return resolve_llm_plan_prompts(req,default_system="SYSTEM")[0]
        prompt=system("typology:tailiang_timber_hall")
        schema=get_typology("tailiang_timber_hall").param_schema
        for key in ("includeCaisson","includeRaisedRidge","includeBeamPainting","includeCrossArms",
                    "rafter_block","ridge_slab_block","beam_band_block","fascia_block","aisle_block"):
            self.assertIn(key,schema)
            self.assertIn(key,prompt)
        for text in ("不要使用 typology:tailiang_timber_hall","自由设计木构大殿","typology:unknown_cloud"):
            self.assertNotIn("includeRaisedRidge",system(text))
        source=self.hall()
        source["components"][0]["params"].update(includeCeiling=False,roofOverhang=1,roofType="xie_shan")
        text="设置明间藻井，增加二跳横拱，加高正脊，正脊半砖用minecraft:brick_slab"
        for _ in range(2):
            source=apply_building_contract(source,text,finalize=True)
            params=source["components"][0]["params"]
            self.assertFalse(params["includeCeiling"])
            self.assertEqual("minecraft:brick_slab",params["ridge_slab_block"])
            self.assertTrue(params["includeRaisedRidge"])
            notes=source["proportion_hints"]["chinese_material_contract"]["execution_notes"]
            self.assertEqual({"includeCaisson":"blocked","includeCrossArms":"inactive"},
                             {note["property"]:note["status"] for note in notes})
        params.update(includeCeiling=True,roofOverhang=3)
        apply_chinese_material_contract(source,"")
        self.assertNotIn("execution_notes",source["proportion_hints"]["chinese_material_contract"])

    def test_raised_ridge_and_materials_preserve_cap_choice(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(includeRidgeCaps=False,roofRise=9)
        apply_chinese_material_contract(plan,'加高正脊，屋脊用minecraft:bricks，正脊半砖用minecraft:brick_slab')
        self.assertTrue(params['includeRaisedRidge'])
        self.assertEqual('minecraft:bricks',params['ridge_block'])
        self.assertEqual('minecraft:brick_slab',params['ridge_slab_block'])
        self.assertFalse(params['includeRidgeCaps'])
        self.assertEqual(9,params['roofRise'])
        apply_chinese_material_contract(plan,'不要加高正脊')
        self.assertFalse(params['includeRaisedRidge'])
        plain=self.hall()
        apply_chinese_material_contract(plain,'云纹屋脊用minecraft:stone，正脊半砖用minecraft:stone_slab')
        self.assertNotIn('includeRaisedRidge',plain['components'][0]['params'])

    def test_independent_eave_finishes_preserve_omissions(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(includeRafters=False,includeFlyingRafters=False,trim_block='minecraft:stone')
        apply_chinese_material_contract(plan,'椽身用minecraft:oak_log，飞椽子用minecraft:birch_slab，封檐板用minecraft:bricks')
        self.assertEqual('minecraft:oak_log',params['rafter_block'])
        self.assertEqual('minecraft:birch_slab',params['flying_rafter_block'])
        self.assertEqual('minecraft:bricks',params['fascia_block'])
        apply_chinese_material_contract(plan,'不要飞椽子用minecraft:stone，不要封檐板用minecraft:stone，云纹用minecraft:gold_block')
        self.assertEqual('minecraft:birch_slab',params['flying_rafter_block'])
        self.assertEqual('minecraft:bricks',params['fascia_block'])
        self.assertEqual('minecraft:stone',params['trim_block'])
        self.assertFalse(params['includeRafters'])
        self.assertFalse(params['includeFlyingRafters'])

    def test_cross_arms_do_not_enable_omitted_brackets(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(includeBrackets=False,roofOverhang=1)
        apply_chinese_material_contract(plan,'增加二跳横拱')
        self.assertTrue(params['includeCrossArms'])
        self.assertFalse(params['includeBrackets'])
        self.assertEqual(1,params['roofOverhang'])
        apply_chinese_material_contract(plan,'不要设置二跳横拱')
        self.assertFalse(params['includeCrossArms'])
        plain=self.hall()
        apply_chinese_material_contract(plain,'横拱附近采用星云纹')
        self.assertNotIn('includeCrossArms',plain['components'][0]['params'])

    def test_architrave_parts_keep_base_colour_and_explicit_switch(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(beam_paint_block='minecraft:stone',includeBeamPainting=False)
        apply_chinese_material_contract(plan,'额枋枋心用minecraft:gold_block，找头用minecraft:blue_terracotta，箍头用minecraft:bricks')
        self.assertEqual('minecraft:gold_block',params['beam_centre_block'])
        self.assertEqual('minecraft:blue_terracotta',params['beam_shoulder_block'])
        self.assertEqual('minecraft:bricks',params['beam_band_block'])
        apply_chinese_material_contract(plan,'不要额枋箍头用minecraft:stone，云纹用minecraft:stone')
        self.assertEqual('minecraft:bricks',params['beam_band_block'])
        self.assertFalse(params['includeBeamPainting'])
        self.assertEqual('minecraft:stone',params['beam_paint_block'])

    def test_architrave_colour_does_not_repaint_brackets(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(paint_block='minecraft:green_terracotta',includeBrackets=False)
        apply_chinese_material_contract(plan,'设置额枋彩画，额枋彩画用minecraft:blue_terracotta')
        self.assertTrue(params['includeBeamPainting'])
        self.assertEqual('minecraft:blue_terracotta',params['beam_paint_block'])
        self.assertEqual('minecraft:green_terracotta',params['paint_block'])
        self.assertFalse(params['includeBrackets'])
        apply_chinese_material_contract(plan,'不要设置额枋彩画，不要额枋彩画用minecraft:stone')
        self.assertFalse(params['includeBeamPainting'])
        self.assertEqual('minecraft:blue_terracotta',params['beam_paint_block'])
        plain=self.hall()
        apply_chinese_material_contract(plain,'流云纹额枋，额枋彩画用minecraft:stone')
        self.assertNotIn('includeBeamPainting',plain['components'][0]['params'])

    def test_caisson_explicit_only(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(includeCeiling=False,caisson_block='minecraft:stone')
        apply_chinese_material_contract(plan,'设置明间藻井，藻井边框用minecraft:gold_block')
        self.assertTrue(params['includeCaisson'])
        self.assertFalse(params['includeCeiling'])
        self.assertEqual('minecraft:gold_block',params['caisson_block'])
        apply_chinese_material_contract(plan,'不要设置明间藻井')
        self.assertFalse(params['includeCaisson'])
        plain=self.hall()
        apply_chinese_material_contract(plain,'云纹星图装饰，藻井用minecraft:stone')
        self.assertNotIn('includeCaisson',plain['components'][0]['params'])

    def test_hall_ceiling_and_aisle_do_not_replace_general_floor_or_open_entrance(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(floor_block='minecraft:stone',includeEntrance=False)
        apply_chinese_material_contract(plan,'设置室内天花，天花板用minecraft:birch_planks，明间铺地用minecraft:andesite。')
        self.assertTrue(params['includeCeiling'])
        self.assertEqual('minecraft:birch_planks',params['ceiling_block'])
        self.assertEqual('minecraft:andesite',params['aisle_block'])
        self.assertEqual('minecraft:stone',params['floor_block'])
        self.assertFalse(params['includeEntrance'])
        apply_chinese_material_contract(plan,'取消天花板，不要明间地面用minecraft:bricks')
        self.assertFalse(params['includeCeiling'])
        self.assertEqual('minecraft:andesite',params['aisle_block'])
        plain=self.hall()
        apply_chinese_material_contract(plain,'天花板用minecraft:stone')
        self.assertNotIn('includeCeiling',plain['components'][0]['params'])

    def test_entrance_finishes_do_not_open_a_closed_hall(self):
        plan=self.hall()
        params=plan['components'][0]['params']
        params.update(includeEntrance=False, includeWindows=False)
        apply_chinese_material_contract(plan,'增加收拢隔扇，门槛用minecraft:stone，门楣用minecraft:oak_log，'
                                       '隔扇裙板用minecraft:birch_planks，横披窗用minecraft:glass。')
        self.assertTrue(params['includeFoldedScreens'])
        self.assertEqual('minecraft:stone',params['threshold_block'])
        self.assertEqual('minecraft:oak_log',params['door_lintel_block'])
        self.assertEqual('minecraft:birch_planks',params['door_panel_block'])
        self.assertEqual('minecraft:glass',params['transom_block'])
        self.assertFalse(params['includeEntrance'])
        self.assertFalse(params['includeWindows'])
        apply_chinese_material_contract(plan,'取消收拢隔扇，不要门槛用minecraft:bricks')
        self.assertFalse(params['includeFoldedScreens'])
        self.assertEqual('minecraft:stone',params['threshold_block'])

    def test_window_details_keep_the_lattice_and_window_opt_out(self):
        source=self.hall()
        source['components'][0]['params'].update(includeWindows=False, window_block='minecraft:iron_bars')
        out=apply_building_contract(source,'窗间竖框用minecraft:oak_log，窗下裙板采用minecraft:birch_planks。',finalize=True)
        params=out['components'][0]['params']
        self.assertEqual('minecraft:oak_log',params['window_mullion_block'])
        self.assertEqual('minecraft:birch_planks',params['window_panel_block'])
        self.assertFalse(params['includeWindows'])
        self.assertEqual('minecraft:iron_bars',params['window_block'])
        apply_chinese_material_contract(out,'不要窗间竖框用minecraft:bricks，窗下裙板用未知材质。')
        self.assertEqual('minecraft:oak_log',params['window_mullion_block'])
        self.assertEqual('minecraft:birch_planks',params['window_panel_block'])

    def test_porch_rails_are_scoped_and_independent_of_steps(self):
        plan=self.hall()
        apply_chinese_material_contract(plan,'设置外廊栏杆，增加外廊望柱，外廊栏板用minecraft:bricks，外廊望柱用minecraft:andesite。')
        params=plan['components'][0]['params']
        self.assertTrue(params['includePorchRailings'])
        self.assertTrue(params['includePorchPosts'])
        self.assertEqual('minecraft:bricks',params['porch_rail_block'])
        self.assertEqual('minecraft:andesite',params['porch_post_block'])
        self.assertNotIn('includeStairRailings',params)
        apply_chinese_material_contract(plan,'取消外廊望柱')
        self.assertFalse(params['includePorchPosts'])
        self.assertTrue(params['includePorchRailings'])

    def test_stair_rail_request_is_separate_from_materials_and_porch(self):
        plan=self.hall()
        apply_chinese_material_contract(plan,'设置踏道栏杆，踏道栏板用minecraft:bricks，踏道望柱用minecraft:andesite。')
        params=plan['components'][0]['params']
        self.assertTrue(params['includeStairRailings'])
        self.assertEqual('minecraft:bricks',params['stair_rail_block'])
        self.assertEqual('minecraft:andesite',params['stair_post_block'])
        self.assertNotIn('includePorchRailings',params)
        apply_chinese_material_contract(plan,'不要设置踏道栏杆')
        self.assertFalse(params['includeStairRailings'])
        plain=self.hall()
        apply_chinese_material_contract(plain,'踏道栏板用minecraft:bricks')
        self.assertNotIn('includeStairRailings',plain['components'][0]['params'])

    def test_terrace_materials_are_independent_and_do_not_enable_steps(self):
        source=self.hall()
        source['components'][0]['params'].update(includeEntranceSteps=False, floor_block='minecraft:oak_planks')
        out=apply_building_contract(source, '台基基座用minecraft:andesite，台身用minecraft:stone，'
                '台基压顶采用minecraft:smooth_stone，入口踏步使用minecraft:quartz_stairs，踏步侧面用minecraft:bricks。', finalize=True)
        params=out['components'][0]['params']
        self.assertEqual('minecraft:andesite',params['plinth_base_block'])
        self.assertEqual('minecraft:stone',params['plinth_body_block'])
        self.assertNotIn('foundation_block',params)
        self.assertEqual('minecraft:smooth_stone',params['plinth_edge_block'])
        self.assertEqual('minecraft:quartz_stairs',params['stair_block'])
        self.assertEqual('minecraft:bricks',params['stair_side_block'])
        self.assertEqual('minecraft:oak_planks',params['floor_block'])
        self.assertFalse(params['includeEntranceSteps'])

    def test_terrace_negation_preserves_planned_material(self):
        source=self.hall()
        source['components'][0]['params']['plinth_edge_block']='minecraft:andesite'
        apply_chinese_material_contract(source,'不要台基压顶用minecraft:bricks，不要入口踏步侧面用minecraft:stone，入口踏步用未知材质。')
        params=source['components'][0]['params']
        self.assertEqual('minecraft:andesite',params['plinth_edge_block'])
        self.assertNotIn('stair_block',params)
        self.assertNotIn('stair_side_block',params)

    def test_explicit_materials_and_paint_opt_out_pass_through_contract(self):
        plan=apply_building_contract(self.hall(), '墙体使用白色混凝土，屋面采用minecraft:bricks，柱子使用橡木原木，不要彩画。', finalize=True)
        params=plan['components'][0]['params']
        self.assertEqual('minecraft:white_concrete',params['wall_block'])
        self.assertEqual('minecraft:bricks',params['roof_block'])
        self.assertEqual('minecraft:oak_log',params['pillar_block'])
        self.assertFalse(params['includePainting'])
        self.assertNotIn('capability_gap',plan)

    def test_paint_material_does_not_enable_paint_and_brackets_are_independent(self):
        plan=self.hall()
        plan['components'][0]['params']['includePainting']=False
        apply_chinese_material_contract(plan,'彩画采用蓝色陶瓦，设置斗拱。')
        params=plan['components'][0]['params']
        self.assertEqual('minecraft:blue_terracotta',params['paint_block'])
        self.assertFalse(params['includePainting'])
        self.assertTrue(params['includeBrackets'])

    def test_conflicts_and_scopes_do_not_apply_partial_updates(self):
        for text in ['设置彩画，不要彩画', '第一栋墙体使用石砖', '墙体使用石砖，墙体使用白色混凝土']:
            plan=self.hall();before=deepcopy(plan['components'])
            apply_chinese_material_contract(plan,text)
            self.assertEqual(before,plan['components'])
            self.assertEqual('E_CHINESE_MATERIAL_CONTRACT',plan['capability_gap']['code'])
        plan=self.hall();plan['components'].append(deepcopy(plan['components'][0]))
        apply_chinese_material_contract(plan,'不要彩画')
        self.assertEqual('E_CHINESE_MATERIAL_CONTRACT',plan['capability_gap']['code'])

    def test_negated_materials_and_other_routes_are_preserved(self):
        plan=self.hall()
        apply_chinese_material_contract(plan,'不要墙体使用石砖')
        self.assertNotIn('wall_block',plan['components'][0]['params'])
        other={'components':[{'component_type':'MASS_MAIN','params':{}}]}
        before=deepcopy(other)
        apply_chinese_material_contract(other,'不要彩画')
        self.assertEqual(before,other)
