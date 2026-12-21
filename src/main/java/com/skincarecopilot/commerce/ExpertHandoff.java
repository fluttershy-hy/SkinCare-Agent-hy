package com.skincarecopilot.commerce;

import java.math.BigDecimal;
import java.util.List;

/** 精简载荷只携带可核验事实与引用；完整资料继续放在当前 Run，不另建跨轮事实来源。 */
public final class ExpertHandoff {
    private ExpertHandoff() { }
    public record Fact(String statement,String evidenceRef) { }
    public record ProductFinding(String productId,String name,String specificationKey,String sourceUrl,
            List<Fact> findings,List<String> gaps) { }
    public record QuoteFinding(String offerId,String productId,String status,BigDecimal total,String currency,
            String evidenceRef) { }
    public record Payload(String traceId,int requirementVersion,String status,List<ProductFinding> products,
            List<QuoteFinding> quotes,List<String> unconfirmed) { }
    public record Transfer(String stage,int requirementVersion,int rawUtf8Bytes,int sentUtf8Bytes,
            int itemCount,List<String> evidenceRefs) { }
}
