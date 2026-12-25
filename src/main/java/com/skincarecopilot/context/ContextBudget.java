package com.skincarecopilot.context;

import java.nio.charset.StandardCharsets;
import dev.langchain4j.model.chat.request.ChatRequest;

/** UTF-8 byte count plus framing: deliberately conservative, NOT an exact tokenizer. */
public final class ContextBudget {
    public static final String METHOD="ESTIMATED_UTF8_BYTES_PLUS_FRAMING";
    private ContextBudget(){}
    public static int estimate(String value){return value==null?0:value.getBytes(StandardCharsets.UTF_8).length;}
    public static int estimate(ChatRequest request){
        long n=256L+estimate(String.valueOf(request.parameters()));
        for(var m:request.messages())n+=64L+estimate(m.toString());
        return (int)Math.min(Integer.MAX_VALUE,n);
    }
    public static String prefix(String text,int maxBytes){
        if(text==null)return "";
        int end=0,used=0;
        while(end<text.length()){
            int c=text.codePointAt(end),bytes=c<=127?1:c<=2047?2:c<=65535?3:4;
            if(used+bytes>maxBytes)break;
            used+=bytes;end+=Character.charCount(c);
        }
        return text.substring(0,end);
    }
}
