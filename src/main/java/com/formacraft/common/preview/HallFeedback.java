package com.formacraft.common.preview;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.math.BlockPos;
import java.util.ArrayList;
import java.util.List;

/** Immutable diagnostics attached to exactly one outline. */
public record HallFeedback(String summary,List<Note> notes,Comparison comparison) {
    public HallFeedback(String summary,List<Note> notes) { this(summary,notes,null); }
    public record Comparison(java.util.UUID token,boolean repaired,List<BlockPos> changes) {
        public Comparison {
            changes=List.copyOf(changes);
            if(token==null || changes.isEmpty() || changes.size()>32) throw new IllegalArgumentException("hall changes");
        }
    }
    public static final HallFeedback EMPTY=new HallFeedback("",List.of());
    public static final int MAX_NOTES=12, MAX_POINTS=8;
    public record Note(boolean priority,String text,List<BlockPos> points) {
        public Note {
            points=List.copyOf(points);
            if(points.size()>MAX_POINTS || text.length()>128) throw new IllegalArgumentException("hall note");
        }
    }
    public HallFeedback {
        notes=List.copyOf(notes);
        if(notes.size()>MAX_NOTES || summary.length()>128) throw new IllegalArgumentException("hall summary");
    }
    public void write(PacketByteBuf buf) {
        buf.writeString(summary,128);
        buf.writeVarInt(notes.size());
        for(var note:notes) {
            buf.writeBoolean(note.priority());
            buf.writeString(note.text(),128);
            buf.writeVarInt(note.points().size());
            for(var p:note.points()) buf.writeBlockPos(p);
        }
        if(comparison!=null) {
            buf.writeUuid(comparison.token());
            buf.writeBoolean(comparison.repaired());
            buf.writeVarInt(comparison.changes().size());
            for(var p:comparison.changes()) buf.writeBlockPos(p);
        }
    }
    private static int count(PacketByteBuf buf,int limit) {
        int n=buf.readVarInt();
        if(n<0 || n>limit) throw new IllegalArgumentException("hall preview count");
        return n;
    }
    public static HallFeedback read(PacketByteBuf buf) {
        String summary=buf.readString(128);
        var notes=new ArrayList<Note>();
        for(int n=count(buf,MAX_NOTES);n>0;n--) {
            boolean priority=buf.readBoolean();
            String text=buf.readString(128);
            var points=new ArrayList<BlockPos>();
            for(int k=count(buf,MAX_POINTS);k>0;k--) points.add(buf.readBlockPos());
            notes.add(new Note(priority,text,points));
        }
        if(!buf.isReadable()) return new HallFeedback(summary,notes);
        var token=buf.readUuid();
        boolean repaired=buf.readBoolean();
        var changes=new ArrayList<BlockPos>();
        for(int k=count(buf,32);k>0;k--) changes.add(buf.readBlockPos());
        return new HallFeedback(summary,notes,new Comparison(token,repaired,changes));
    }
}
