package com.feijimiao.xianyuassistant.entity.enums;

public enum ClaudeToolNameEnum {
    FILE_READ("file_read", "文件读取"),
    PYTHON_EXEC("python_exec", "Python 代码执行"),
    WEB_SEARCH("web_search", "联网搜索"),
    IMAGE_GEN("image_gen", "图片生成");

    private final String code;
    private final String desc;

    ClaudeToolNameEnum(String code, String desc) { this.code = code; this.desc = desc; }
    public String getCode() { return code; }
    public String getDesc() { return desc; }
}
