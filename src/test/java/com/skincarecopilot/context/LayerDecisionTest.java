package com.skincarecopilot.context;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LayerDecisionTest {
    final LayeredPolicy policy=LayeredPolicy.defaults();
    @Test void lowPressureNeverSummarizesAndL2EnoughDoesNotEscalate(){
        assertEquals(LayerDecision.Action.NORMAL,LayerDecision.decide(5000,5000,false,false,false,10000,policy).action());
        assertEquals(LayerDecision.Action.L2_APPLY,LayerDecision.decide(7000,5200,true,true,false,10000,policy).action());
    }
    @Test void insufficientReclaimAndNaturalHistoryEscalate(){
        assertTrue(LayerDecision.decide(9200,8800,true,true,false,10000,policy).needsSummary());
        assertTrue(LayerDecision.decide(8800,8800,false,false,false,10000,policy).needsSummary());
    }
    @Test void boundariesAndWaitingNeverOverrideSafety(){
        assertFalse(LayerDecision.decide(8499,8499,true,false,true,10000,policy).needsSummary());
        assertTrue(LayerDecision.decide(8500,8500,true,false,true,10000,policy).needsSummary());
        assertTrue(LayerDecision.decide(10001,10001,true,false,true,10000,policy).needsSummary());
        assertThrows(IllegalArgumentException.class,()->new LayeredPolicy(.9,.8,1024,64,64));
    }
}
