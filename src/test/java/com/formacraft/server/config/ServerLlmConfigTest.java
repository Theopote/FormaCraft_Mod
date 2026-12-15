package com.formacraft.server.config;

import com.formacraft.common.model.request.FormaRequest;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerLlmConfigTest {
    private FormaRequest clientRequest() {
        FormaRequest request = new FormaRequest();
        request.setApiKey("client-secret");
        request.setLlmBaseUrl("https://attacker.invalid/v1");
        request.setLlmProvider("client-provider");
        request.setModel("client-model");
        request.setSearchApiKey("client-tavily-secret");
        request.setSearchProvider("tavily");
        request.setGoogleCseCx("client-cse-cx");
        return request;
    }
    @Test void dedicatedServerReplacesClientCredentialsAndDestination() {
        FormaRequest request = clientRequest();
        ServerLlmConfig.apply(request, true);
        assertNotEquals("client-secret", request.getApiKey());
        assertNotEquals("https://attacker.invalid/v1", request.getLlmBaseUrl());
        assertNotEquals("client-provider", request.getLlmProvider());
        assertNotEquals("client-model", request.getModel());
        assertNotEquals("client-tavily-secret", request.getSearchApiKey());
        assertNotEquals("tavily", request.getSearchProvider());
        assertNotEquals("client-cse-cx", request.getGoogleCseCx());
    }
    @Test void integratedServerPreservesLocalSettings() {
        FormaRequest request = clientRequest();
        ServerLlmConfig.apply(request, false);
        assertEquals("client-secret", request.getApiKey());
        assertEquals("https://attacker.invalid/v1", request.getLlmBaseUrl());
        assertEquals("client-tavily-secret", request.getSearchApiKey());
        assertEquals("client-cse-cx", request.getGoogleCseCx());
    }
    @Test void clearsClientInjectedPromptsOnDedicatedAndIntegrated() {
        FormaRequest dedicated = clientRequest();
        dedicated.setSystemPrompt("INJECT_SYS");
        dedicated.setUserPrompt("INJECT_USR");
        ServerLlmConfig.apply(dedicated, true);
        assertNull(dedicated.getSystemPrompt());
        assertNull(dedicated.getUserPrompt());

        FormaRequest integrated = clientRequest();
        integrated.setSystemPrompt("INJECT_SYS");
        integrated.setUserPrompt("INJECT_USR");
        ServerLlmConfig.apply(integrated, false);
        assertNull(integrated.getSystemPrompt());
        assertNull(integrated.getUserPrompt());
    }

    @Test void d6_24_proxyModelsStripsClientBearerOnDedicated() {
        assertNotEquals("client-bearer-secret",
                ServerLlmConfig.resolveProxyModelsBearer("client-bearer-secret", true));
        assertEquals("client-bearer-secret",
                ServerLlmConfig.resolveProxyModelsBearer("client-bearer-secret", false));
    }

    @Test void r8_01_proxyModelsStripsClientProviderAndBaseUrlOnDedicated() {
        String malicious = "provider=openai_compat&base_url=https://attacker.example/v1&api_key=leak&limit=20";
        String dedicated = ServerLlmConfig.rewriteProxyModelsQuery(malicious, true);
        assertFalse(dedicated.contains("attacker.example"), "Dedicated must strip client base_url: " + dedicated);
        assertFalse(dedicated.contains("openai_compat"), "Dedicated must strip client provider: " + dedicated);
        assertFalse(dedicated.contains("api_key="), "Dedicated must strip client api_key: " + dedicated);
        assertTrue(dedicated.contains("limit=20"), "Safe query params should remain: " + dedicated);

        String integrated = ServerLlmConfig.rewriteProxyModelsQuery(malicious, false);
        assertEquals(malicious, integrated);
    }
}
