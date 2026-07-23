package com.paicli.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaiCliConfigTest {

    @Test
    void stripsOptionalQuotesFromDotEnvValues(@TempDir Path tempHome) throws Exception {
        String previousHome = System.getProperty("user.home");
        try {
            System.setProperty("user.home", tempHome.toString());
            Files.writeString(tempHome.resolve(".env"), """
                    PAICLIQUOTEDTEST_API_KEY="sk-from-double-quotes"
                    PAICLIQUOTEDTEST_MODEL='model-from-single-quotes'
                    PAICLIQUOTEDTEST_BASE_URL="https://example.test/v1"
                    """);

            PaiCliConfig config = new PaiCliConfig();

            assertEquals("sk-from-double-quotes", config.getApiKey("paicliquotedtest"));
            assertEquals("model-from-single-quotes", config.getModel("paicliquotedtest"));
            assertEquals("https://example.test/v1", config.getBaseUrl("paicliquotedtest"));
        } finally {
            System.setProperty("user.home", previousHome);
        }
    }
}
