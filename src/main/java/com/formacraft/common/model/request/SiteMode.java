package com.formacraft.common.model.request;

/** The client and server share one definition of the optional BUILD prefixes. */
public enum SiteMode {
    NORMAL("默认",""),
    AUTO("选址","【自动选址】"),
    STREET("临街","【自动选址】【临街朝向】"),
    WALK("步道","【自动选址】【内部步道】"),
    PLAZA("广场","【自动选址】【内部步道】【庭院广场】");

    public final String label;
    private final String prefix;
    SiteMode(String label,String prefix) { this.label=label; this.prefix=prefix; }

    public static SiteMode parse(String text) {
        if(text==null) return NORMAL;
        String raw=text.stripLeading();
        SiteMode best=NORMAL;
        for(var mode:values())
            if(mode.prefix.length()>best.prefix.length() && raw.startsWith(mode.prefix)) best=mode;
        return best;
    }

    public static SiteMode of(FormaRequest req) {
        String mode=req.getPromptMode();
        if(mode!=null && !mode.isBlank() && !"BUILD".equalsIgnoreCase(mode.trim())) return NORMAL;
        String text=req.getUserMessage();
        return parse(text==null || text.isBlank() ? req.getRequestText() : text);
    }

    public String apply(String text,boolean build,boolean locked) {
        if(!build || locked || text==null || text.isBlank() || text.stripLeading().startsWith("【山地错层】") || parse(text)!=NORMAL) return text;
        return prefix+text;
    }
}
