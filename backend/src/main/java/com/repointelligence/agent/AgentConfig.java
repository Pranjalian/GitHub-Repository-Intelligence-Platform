package com.repointelligence.agent;

import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Investigations run on their own bounded pool, apart from the analysis, indexing and request threads, so a
 * long investigation can never delay an analysis and the number of simultaneous AI-using runs is capped.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AgentProperties.class)
public class AgentConfig {

	@Bean(name = "agentRunExecutor")
	ThreadPoolTaskExecutor agentRunExecutor(AgentProperties properties) {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setThreadNamePrefix("agent-run-");
		executor.setCorePoolSize(properties.maxConcurrentRuns());
		executor.setMaxPoolSize(properties.maxConcurrentRuns());
		executor.setQueueCapacity(properties.queueCapacity());
		executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
		return executor;
	}

}
