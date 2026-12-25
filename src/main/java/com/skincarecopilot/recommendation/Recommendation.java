package com.skincarecopilot.recommendation;

import java.math.BigDecimal;
import java.util.List;

/** 推荐证据与本轮条件。UNKNOWN 不会被转换为通过。 */
public final class Recommendation {
    private Recommendation() { }
    public enum Status { PASS, FAIL, UNKNOWN }
    public record Requirements(int revision, String skinType, String goal, String category,
            List<String> avoid, BigDecimal budget, String currency, String market,
            String version, List<String> preferences, String conflict, String deliveryRegion, int quantity,
            boolean landedBudget, String productId) {
        public Requirements(int revision, String skinType, String goal, String category, List<String> avoid,
                BigDecimal budget, String currency, String market, String version, List<String> preferences, String conflict) {
            this(revision,skinType,goal,category,avoid,budget,currency,market,version,preferences,conflict,null,1,true,null);
        }
    }
    public record Candidate(String id, String name, String quantity, String category, String market,
            String version, String url, String fetchedAt, List<String> ingredients,
            Status completeness, String origin, String evidence, BigDecimal price,
            String currency, boolean priceVerified) { }
    public record Check(String constraint, Status status, String reason) { }
    public record Assessment(Candidate candidate, List<Check> checks, Status status, List<String> rankingReasons, Status versionMatch) { }
    public record State(Requirements requirements, List<Candidate> candidates, String searchKey,
            String fetchedAt, List<Assessment> assessed, com.skincarecopilot.commerce.Collaboration.Report collaboration, Long preferenceRevision, String effectiveConditionsKey) {
        public State(Requirements requirements,List<Candidate> candidates,String searchKey,String fetchedAt,List<Assessment> assessed,com.skincarecopilot.commerce.Collaboration.Report collaboration,Long preferenceRevision){
            this(requirements,candidates,searchKey,fetchedAt,assessed,collaboration,preferenceRevision,null);
        }
        public State(Requirements requirements,List<Candidate> candidates,String searchKey,String fetchedAt,List<Assessment> assessed,com.skincarecopilot.commerce.Collaboration.Report collaboration){
            this(requirements,candidates,searchKey,fetchedAt,assessed,collaboration,null);
        }
        public State(Requirements requirements,List<Candidate> candidates,String searchKey,String fetchedAt,List<Assessment> assessed) {
            this(requirements,candidates,searchKey,fetchedAt,assessed,null);
        }
    }
    public record Report(Requirements requirements, List<Assessment> results, int searches,
            int verifications, boolean reused, List<String> issues, com.skincarecopilot.commerce.Collaboration.Report collaboration) {
        public Report(Requirements requirements,List<Assessment> results,int searches,int verifications,boolean reused,List<String> issues) {
            this(requirements,results,searches,verifications,reused,issues,null);
        }
    }
}
