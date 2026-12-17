package com.paytrace.detect;

import com.paytrace.domain.Finding;
import com.paytrace.domain.TransactionTrace;

import java.util.List;

/**
 * One failure rule. An empty list means the rule did not fire.
 */
public interface Detector {

    List<Finding> detect(TransactionTrace trace, AnalysisContext context);
}
