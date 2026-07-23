package com.paicli.tool;

import com.paicli.llm.LlmClient;

import java.util.List;

//统一封装 MCP Tool 返回给大模型（LLM）的结果，既支持文本结果，也支持图片结果。

/**
 * record自动生成。
 * 成员变量
 * 构造方法
 * getter
 */
public record ToolOutput(String text, List<LlmClient.ContentPart> imageParts) {
    public ToolOutput {
        text = text == null ? "" : text;
        imageParts = imageParts == null ? List.of() : List.copyOf(imageParts);
    }

    public static ToolOutput text(String text) {
        return new ToolOutput(text, List.of());
    }

    public boolean hasImageParts() {
        return !imageParts.isEmpty();
    }
}
