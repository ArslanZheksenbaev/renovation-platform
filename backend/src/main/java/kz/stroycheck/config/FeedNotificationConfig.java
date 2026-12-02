package kz.stroycheck.config;

import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Executor for the "new order" broadcast to brigades (TZ-4): the publication does not wait for it.
 */
@Configuration
public class FeedNotificationConfig {

    public static final String EXECUTOR_BEAN = "feedNotificationExecutor";

    @Bean(name = EXECUTOR_BEAN, destroyMethod = "shutdown")
    public Executor feedNotificationExecutor() {
        ThreadPoolExecutor executor =
                new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(100), r -> {
                    Thread t = new Thread(r, "feed-notifications");
                    t.setDaemon(true);
                    return t;
                });
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        return executor;
    }
}
