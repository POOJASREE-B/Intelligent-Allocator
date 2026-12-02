package com.intelligentallocator.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** When the ranker retrains itself: never on too little evidence, and not on every single answer. */
class RankerRetrainRuleTest {
    @Test
    void doesNothingBelowTheMinimumNumberOfOutcomes() {
        assertThat(RankerModelService.shouldRetrain(0, 0)).isFalse();
        assertThat(RankerModelService.shouldRetrain(RankerModelService.MIN_OUTCOMES - 1, 0)).isFalse();
    }

    @Test
    void trainsTheFirstTimeAsSoonAsThereIsEnoughEvidence() {
        assertThat(RankerModelService.shouldRetrain(RankerModelService.MIN_OUTCOMES, 0)).isTrue();
    }

    @Test
    void waitsForANewBatchOfDecisionsBeforeRetraining() {
        int used = 40;
        assertThat(RankerModelService.shouldRetrain(used + RankerModelService.RETRAIN_EVERY - 1, used)).isFalse();
        assertThat(RankerModelService.shouldRetrain(used + RankerModelService.RETRAIN_EVERY, used)).isTrue();
    }
}
