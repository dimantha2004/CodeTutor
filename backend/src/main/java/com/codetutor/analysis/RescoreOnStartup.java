package com.codetutor.analysis;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;

/**
 * After a calibration change (weights, scaling factor or enabled rules), start the backend once with
 * {@code codetutor.scoring.rescore-on-startup=true} to recompute all stored scores (docs/scoring-design.md, section 8).
 */
@Component
@ConditionalOnBooleanProperty("codetutor.scoring.rescore-on-startup")
class RescoreOnStartup implements ApplicationRunner {

    private final AnalysisService analysis;

    RescoreOnStartup(AnalysisService analysis) {
        this.analysis = analysis;
    }

    @Override
    public void run(ApplicationArguments args) {
        int commits = analysis.rescoreAll();
        System.getLogger(RescoreOnStartup.class.getName())
                .log(System.Logger.Level.INFO, "Rescored " + commits + " analysed commit(s)");
    }
}
