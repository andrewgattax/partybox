package ch.usi.partyboxbe.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Scheduler dedicato ai timeout di dominio (signup, misura).
 * Ha un nome proprio per non interferire con il {@code taskScheduler} di Spring Integration:
 * va iniettato con {@code @Qualifier(SchedulingConfig.TIMEOUT_SCHEDULER)}.
 */
@Configuration(proxyBeanMethods = false)
public class SchedulingConfig {

    public static final String TIMEOUT_SCHEDULER = "partyboxTimeoutScheduler";

    @Bean(name = TIMEOUT_SCHEDULER)
    public ThreadPoolTaskScheduler partyboxTimeoutScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("partybox-timer-");
        // i timeout vengono spesso cancellati prima di scadere: non tenerli in coda
        scheduler.setRemoveOnCancelPolicy(true);
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        return scheduler;
    }
}
