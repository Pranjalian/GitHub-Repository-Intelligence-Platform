package com.repointelligence.common.security;

import com.repointelligence.common.user.CurrentUser;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class OwnershipConfig implements WebMvcConfigurer {

	private final CurrentUser currentUser;

	private final JdbcTemplate jdbc;

	OwnershipConfig(CurrentUser currentUser, JdbcTemplate jdbc) {
		this.currentUser = currentUser;
		this.jdbc = jdbc;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new OwnershipInterceptor(currentUser, jdbc)).addPathPatterns("/api/**");
	}

}
