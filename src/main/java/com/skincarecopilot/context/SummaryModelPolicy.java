package com.skincarecopilot.context;

import java.net.URI;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Provider options apply only to the history-summary client, never the main answer client. */
@Component
public record SummaryModelPolicy(String thinkingMode) {
    public SummaryModelPolicy(@Value("${SKINCARE_CONTEXT_SUMMARY_THINKING:AUTO}") String thinkingMode){
        if(!java.util.Set.of("AUTO","DISABLED","PROVIDER_DEFAULT").contains(thinkingMode))
            throw new IllegalArgumentException("Unsupported summary thinking mode");
        this.thinkingMode=thinkingMode;
    }
    public Map<String,Object> parameters(String baseUrl,String model){
        boolean disable=thinkingMode.equals("DISABLED");
        if(thinkingMode.equals("AUTO")){
            try {disable="api.deepseek.com".equalsIgnoreCase(URI.create(baseUrl).getHost())&&"deepseek-flash".equals(model);}
            catch(IllegalArgumentException e){throw new IllegalArgumentException("Invalid summary model base URL",e);}
        }
        return disable?Map.of("thinking",Map.of("type","disabled")):Map.of();
    }
    public static SummaryModelPolicy defaults(){return new SummaryModelPolicy("AUTO");}
}
