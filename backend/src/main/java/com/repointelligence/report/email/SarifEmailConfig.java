package com.repointelligence.report.email;

import com.repointelligence.report.application.ReportService;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SarifEmailProperties.class)
class SarifEmailConfig {

	@Bean
	RecipientPolicy recipientPolicy(SarifEmailProperties properties) {
		return new RecipientPolicy(properties);
	}

	@Bean
	SendThrottle sarifEmailThrottle(SarifEmailProperties properties, Clock clock) {
		return new SendThrottle(properties.maxSendsPerHour(), clock);
	}

	@Bean
	MailSender mailSender(SarifEmailProperties properties) {
		return new McpSseMailSender(properties);
	}

	@Bean
	SarifEmailService sarifEmailService(ReportService reports, MailSender mailSender, RecipientPolicy policy,
			SendThrottle sarifEmailThrottle, SarifEmailProperties properties) {
		return new SarifEmailService(reports, mailSender, policy, sarifEmailThrottle, properties);
	}

}
