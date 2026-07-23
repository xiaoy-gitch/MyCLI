package com.paicli.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

/**
 * 按环境变量 / .env / 系统属性选择 SearchProvider 实现。
 *
 * 自动选择优先级（未显式 SEARCH_PROVIDER 时）：
 * <ol>
 *   <li>有 {@code GLM_API_KEY} → zhipu（智谱 Web Search，与 GLM 推理共用 Key，国内首选）</li>
 *   <li>有 {@code SERPAPI_KEY} → serpapi（国际通用，付费即开即用）</li>
 *   <li>有 {@code SEARXNG_URL} → searxng（开源自托管，免费）</li>
 *   <li>都没有 → 占位 zhipu provider，isReady() 为 false，由调用方提示用户</li>
 * </ol>
 *
 * 显式 {@code SEARCH_PROVIDER}（zhipu / serpapi / searxng）会跳过自动判断。
 *
 * 这里不做单例缓存，由调用方按需缓存（如 ToolRegistry 的 webSearchProvider 字段）。
 */
public final class SearchProviderFactory {

    private static final Logger log = LoggerFactory.getLogger(SearchProviderFactory.class);

    private SearchProviderFactory() {}

    public static SearchProvider create() {
        String provider = readEnv("SEARCH_PROVIDER");
        String glmKey = readEnv("GLM_API_KEY");
        String zhipuEngine = readEnv("ZHIPU_SEARCH_ENGINE");
        String serpKey = readEnv("SERPAPI_KEY");
        String searxngUrl = readEnv("SEARXNG_URL");

        String chosen = pickProvider(provider, glmKey, serpKey, searxngUrl);
        log.info("SearchProvider chosen: {}", chosen);

        return switch (chosen) {
            case "searxng" -> new SearxngSearchProvider(searxngUrl);
            case "serpapi" -> new SerpApiSearchProvider(serpKey);
            default -> new ZhipuSearchProvider(glmKey, zhipuEngine);
        };
    }

    static String pickProvider(String explicit, String glmKey, String serpKey, String searxngUrl) {
        if (explicit != null && !explicit.isBlank()) {
            return explicit.trim().toLowerCase(Locale.ROOT);
        }
        if (glmKey != null && !glmKey.isBlank()) {
            return "zhipu";
        }
        if (serpKey != null && !serpKey.isBlank()) {
            return "serpapi";
        }
        if (searxngUrl != null && !searxngUrl.isBlank()) {
            return "searxng";
        }
        return "zhipu"; // 默认占位（PaiCLI 主要面向 GLM 用户），isReady() 会为 false
    }

    private static String readEnv(String key) {
        // 读取操作系统环境变量:
        /**
         * 例如linux通过：export GLM_API_KEY=abc123
         * String fromEnv = System.getenv("PATH");
         *得到：/usr/bin:/usr/local/bin
         */
        String fromEnv = System.getenv(key);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv.trim();
        }
        //这里不是操作系统变量，而是 JVM 参数：
        /**
         * 例如启动：java -DGLM_API_KEY=abc123 -jar app.jar
         * System.getProperty("GLM_API_KEY") 得到abc123
         */
        String fromProp = System.getProperty(key);
        if (fromProp != null && !fromProp.isBlank()) {
            return fromProp.trim();
        }
        //读取 .env文件
        return readFromDotEnv(key);
    }

    private static String readFromDotEnv(String key) {
        /**
         * 这里创建两个文件路径
         * 1. 当前项目目录/.env
         * 2. 用户目录/.env
         */
        File[] envFiles = {new File(".env"), new File(System.getProperty("user.home"), ".env")};
        //遍历：
        for (File envFile : envFiles) {
            if (!envFile.exists()) continue;
            /**
             * new FileReader(envFile)创建一个字符（它一次读取一个字符）文件读取流，用来读取文件，这个方法比较底层，需要包装一下；
             * BufferedReader 的作用：BufferedReader 提供readLine()方法，按行读取
             * FileReader：负责从文件读取字符
             * BufferedReader：负责缓存字符，并提供高级读取方式
             * 属于 Java IO 的装饰器模式。
             */
            //try-with-resources结构，在文件读取完毕后自动关闭
            try (BufferedReader reader = new BufferedReader(new FileReader(envFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    //跳过空行和注释：
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    //找到目标 key：
                    if (line.startsWith(key + "=")) {
                        return stripOptionalQuotes(line.substring((key + "=").length()).trim());
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }
    //去掉 .env 中包裹的引号：例如KEY="abc123"
    private static String stripOptionalQuotes(String value) {
        if (value == null || value.length() < 2) {
            return value;
        }
        //获取首尾字符：
        char first = value.charAt(0);
        char last = value.charAt(value.length() - 1);

        if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }
}
