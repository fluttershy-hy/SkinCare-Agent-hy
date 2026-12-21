package com.skincarecopilot.commerce;

import com.skincarecopilot.recommendation.Recommendation;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DispatchPolicyTest {
    final DispatchPolicy policy=new DispatchPolicy();
    Recommendation.Requirements needs(){return new Recommendation.Requirements(3,"干皮","保湿","面霜",List.of(),null,"CNY",null,null,List.of(),null,"华东",1,true,null);}
    @Test void basicLookupIsDirectButResearchOffersChoiceRatherThanForcingWorker(){
        assertEquals(DispatchPolicy.Path.DIRECT_TOOL,policy.research("t",3,"supervisor","找保湿面霜",needs()).path());
        var d=policy.research("t",3,"supervisor","比较两款，查成分证据",needs());
        assertEquals(DispatchPolicy.Path.MODEL_CHOICE,d.path());assertEquals("PRODUCT_RESEARCH",d.worker());
        assertFalse(d.reasons().isEmpty());assertEquals(3,d.requirementVersion());assertEquals("t",d.traceId());
    }
    @Test void priceUpdateIsDirectEvenWithManyOffersUnlessComparisonRequested(){
        assertEquals(DispatchPolicy.Path.DIRECT_TOOL,policy.quote("t",4,"supervisor","预算改150元",2,6,true).path());
        assertEquals(DispatchPolicy.Path.MODEL_CHOICE,policy.quote("t",4,"supervisor","再比较商家最低到手价",2,6,true).path());
        assertEquals(DispatchPolicy.Path.DIRECT_TOOL,policy.quote("t",4,"supervisor","比较商家",1,3,false).path());
        assertEquals(DispatchPolicy.Path.SKIP,policy.quote("t",4,"supervisor","比较商家",0,0,false).path());
    }
    @Test void explicitModesRetainTheirBaselineMeaning(){
        assertEquals(DispatchPolicy.Path.MODEL_CHOICE,policy.research("t",3,"single","找保湿面霜",needs()).path());
        assertEquals(DispatchPolicy.Path.DIRECT_TOOL,policy.research("t",3,"direct","比较查证据",needs()).path());
    }
}
