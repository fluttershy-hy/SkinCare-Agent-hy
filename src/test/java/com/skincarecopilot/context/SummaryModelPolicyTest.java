package com.skincarecopilot.context;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SummaryModelPolicyTest {
    @Test void autoTargetsOnlyVerifiedOfficialModel(){
        var p=SummaryModelPolicy.defaults();
        assertEquals("{thinking={type=disabled}}",p.parameters("https://api.deepseek.com/v1","deepseek-flash").toString());
        assertTrue(p.parameters("https://api.deepseek.com.attacker.example","deepseek-flash").isEmpty());
        assertTrue(p.parameters("https://other.example/v1","deepseek-flash").isEmpty());
        assertTrue(p.parameters("https://api.deepseek.com","other-model").isEmpty());
    }
    @Test void explicitGatewayOverrideAndProviderDefaultAreDistinct(){
        assertFalse(new SummaryModelPolicy("DISABLED").parameters("http://127.0.0.1:18761/v1","deepseek-flash").isEmpty());
        assertTrue(new SummaryModelPolicy("PROVIDER_DEFAULT").parameters("https://api.deepseek.com","deepseek-flash").isEmpty());
        assertThrows(IllegalArgumentException.class,()->new SummaryModelPolicy("off"));
    }
}
