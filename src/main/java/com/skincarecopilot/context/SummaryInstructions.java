package com.skincarecopilot.context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Summary task instructions are always the last USER message; cached system/tools remain unchanged. */
public final class SummaryInstructions {
    public static final String MARKER="[HISTORY_SUMMARY_V2]";
    private static final String TEMPLATE=load();
    private SummaryInstructions(){}
    private static String load(){
        try(var in=SummaryInstructions.class.getResourceAsStream("/prompts/history-summary-v2.txt")){
            if(in==null)throw new IllegalStateException("Missing history summary prompt");
            return new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }catch(IOException e){throw new IllegalStateException("Cannot read history summary prompt",e);}
    }
    public static String text(){return render(false);}
    public static String forMainPrefix(){return render(true);}
    private static String render(boolean envelope){
        String protocol=envelope
                ?"本次遵循原系统的 answer/nextQuestion 输出协议：answer 为字符串，字符串内是下述 sections JSON；nextQuestion 为 null。不要在 answer 外另放 sections。"
                :"本次只输出下述 sections JSON，不输出问诊 answer/nextQuestion。";
        return MARKER+"\n"+TEMPLATE.replace("${OUTPUT_PROTOCOL}",protocol)
                .replace("${OUTPUT_PREFIX}",envelope?"answer 字符串内仅放":"仅返回");
    }
}
