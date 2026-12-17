import unittest
from pydantic import ValidationError
from app.models.request_adapter import FormaRequestAdapter
from app.services.prompt_assembly import resolve_llm_plan_prompts, research_user_text
from app.services.site_context import analyze_site, format_site_context, RULES, HEADER


def request(rows, heights=None, structures=()):
    w, h = len(rows[0]), len(rows)
    known = sum(code != "?" for row in rows for code in row)
    grid = dict(minX=0, minZ=0, maxX=w-1, maxZ=h-1, step=1, coverage=known/(w*h),
                surfaceClass=rows, groundRelY=heights or [
                    [None if code == "?" else 0 for code in row] for row in rows])
    site = dict(schemaVersion=1, origin=[-10,64,3], dimension="minecraft:overworld",
                structures=structures, inner=grid, snapshotHash="ab")
    return FormaRequestAdapter.model_validate(dict(requestText="house", fixedBaseY=0,
        playerPos=dict(x=-10,y=64,z=3), siteContext=site)).to_build_request()


class SiteTest(unittest.TestCase):
    def test_slope(self):
        site = request(["...."]*4, [[3,2,1,0]]*4).site_context
        data = analyze_site(site)
        self.assertEqual(("steep","E",1), (data["terrain"],data["downhill"],data["grade"]))
        self.assertEqual("W",data["approach"])
        self.assertEqual(-3,data["edges"]["E"])

    def test_flat_obstructions(self):
        site = request(["...#T","...#!","...LL"], structures=[(0,-1,0,0,5,2)]).site_context
        data = analyze_site(site)
        self.assertEqual((1,0,2,2,0),data["pad"])
        self.assertEqual(2,data["clusters"][0][0])

    def test_river(self):
        data = analyze_site(request([".~."]*6).site_context)
        self.assertEqual("Z",data["water_axis"])
        self.assertAlmostEqual(1/3,data["water_ratio"])
        self.assertIsNone(analyze_site(request(["~~~"]).site_context)["pad"])

    def test_coverage(self):
        self.assertIn("below 80%",format_site_context(request(["..??"])))
        self.assertIn("flat",format_site_context(request(["....?"])))
        self.assertRaises(ValidationError, request, ["..?"], [[0,0,0]])
        self.assertRaises(ValidationError, request, ["."*129]*129)

    def test_prompt(self):
        req = request([".."])
        system, prompt = resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn(RULES,system)
        self.assertLess(prompt.index(HEADER),prompt.index("Fixed base Y"))
        self.assertIn("absolute world Y) = 0",prompt)
        self.assertEqual("house",research_user_text(req,prompt))
        req.site_context.dimension = "other"
        self.assertIn("mismatch",format_site_context(req))
        req.site_context = None
        self.assertEqual("",format_site_context(req))

    def test_budget(self):
        req = request(["."*128]*128,[list(range(128))]*128)
        text = format_site_context(req)
        self.assertIn("downhill=W",text)
        self.assertLessEqual(len((text+RULES).encode()),3000)

    def test_street_and_shore_are_distinct(self):
        req = request(["......."]+["~....R."]*7)
        data = analyze_site(req.site_context)
        self.assertEqual({"E":"paving@1","W":"water@1"},data["frontage"])
        self.assertEqual("E",data["approach"])
        self.assertIn("paving@1",format_site_context(req))

    def test_plaza_and_partial_paving_are_not_streets(self):
        for rows in ([".....RRRRRRRR."]*7, ["......."]*2+[".....R."]*3+["......."]*2):
            self.assertNotIn("E",analyze_site(request(rows).site_context)["frontage"])

    def test_split_level_prompt_is_opt_in(self):
        req=request(["...."])
        req.userMessage="【山地错层】两翼住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("two independent rectangular",system)
        self.assertIn("three or four if requested",system)
        for prefix in ("【山地错层】【自动选址】", "【自动选址】【山地错层】"):
            req.userMessage=prefix+"两翼住宅"
            system,_=resolve_llm_plan_prompts(req,default_system="test")
            self.assertIn("Split-level terrain request",system)
        self.assertNotIn("entrance platform",system)
        req.userMessage="【山地错层】【转折台阶】两翼住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("ground-floor exterior doorway",system)
        req.userMessage="【山地错层】【入口平台】两翼住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("ground-floor exterior doorway",system)
        self.assertNotIn("5x5 forecourt",system)
        req.userMessage="【山地错层】【入口前庭】住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertIn("5x5 forecourt",system)
        self.assertIn("ground-floor exterior doorway",system)
        req.userMessage="普通住宅"
        system,_=resolve_llm_plan_prompts(req,default_system="test")
        self.assertNotIn("Split-level terrain request",system)
