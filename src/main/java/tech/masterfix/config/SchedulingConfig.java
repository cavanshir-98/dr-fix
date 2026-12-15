package tech.masterfix.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables @Scheduled jobs (Google Local Services Ads lead polling). */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
