package com.feijimiao.xianyuassistant.entity.enums;

public enum ClaudeSkillTypeEnum {
    TOOL_CALL(1, "工具调用"),
    CLAUDE_CODE(2, "Claude Code 编排"),
    PLAIN_TEXT(3, "纯文本问答");

    private final int code;
    private final String desc;

    ClaudeSkillTypeEnum(int code, String desc) { this.code = code; this.desc = desc; }
    public int getCode() { return code; }
    public String getDesc() { return desc; }
    public static ClaudeSkillTypeEnum fromCode(int code) {
        for (ClaudeSkillTypeEnum e : values()) if (e.code == code) return e;
        return PLAIN_TEXT;
    }
}
