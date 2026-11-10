package kr.terre.renewal.docai;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 분석 작업자(@Scheduled)를 켠다. 실제로 돌지는 terre.doc-analysis-enabled 로 정한다 */
@Configuration("renewalDocAnalysisConfig")
@EnableScheduling
public class DocAnalysisConfig {
}
