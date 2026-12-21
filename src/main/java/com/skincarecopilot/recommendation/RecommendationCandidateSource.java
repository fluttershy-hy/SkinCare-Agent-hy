package com.skincarecopilot.recommendation;

import java.util.List;

/** 数据源仅提供资料，是否符合约束由推荐服务统一检查。 */
public interface RecommendationCandidateSource {
    List<Recommendation.Candidate> find(String userId, Recommendation.Requirements requirements,
                                       RecommendationService.Budget budget) throws Exception;
}
