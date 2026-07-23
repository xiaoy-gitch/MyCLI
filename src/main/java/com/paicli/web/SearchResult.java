package com.paicli.web;

/**
 * 一条搜索结果。
 *
 * 字段顺序与位置（{@link #position}）从 1 开始，便于 LLM 按编号引用。
 * source 是从 url 解析出的域名（host），用于快速识别一手来源。
 */

/**record（记录类）
 *它的核心作用：用来创建“只保存数据”的不可变对象（DTO、数据传输对象）
 * 第1条结果
 * 标题：Java教程
 * 网址：https://xxx.com
 * 摘要：Java基础介绍
 * 来源：xxx.com
 * 等价于：public final class SearchResult
 * record 自动帮你生成：
 * 成员变量
 * 构造方法
 * getter方法
 * equals()
 * hashCode()
 * toString()
 */
public record SearchResult(int position, String title, String url, String snippet, String source) {
    //snippet：摘要，搜索结果
    public static SearchResult of(int position, String title, String url, String snippet) {
        return new SearchResult(position, safe(title), safe(url), safe(snippet), extractHost(url));
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
    //从 URL 中提取网站域名：
    private static String extractHost(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        try {
            //生成URI对象，并提取域名：www.baidu.com
            String host = java.net.URI.create(url).getHost();
            return host == null ? "" : host;
        } catch (Exception e) {
            return "";
        }
    }
}
