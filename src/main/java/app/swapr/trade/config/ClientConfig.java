package app.swapr.trade.config;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
class ClientConfig {

  private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
  private static final int LISTING_READ_TIMEOUT_MILLIS = 10_000;
  private static final int CHAT_READ_TIMEOUT_MILLIS = 90_000;

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  RestClient listingServiceClient(@Value("${swapr.listing-service-url:}") String baseUrl) {
    return client(baseUrl, LISTING_READ_TIMEOUT_MILLIS);
  }

  @Bean
  RestClient chatServiceClient(@Value("${swapr.chat-service-url:}") String baseUrl) {
    return client(baseUrl, CHAT_READ_TIMEOUT_MILLIS);
  }

  @Bean(destroyMethod = "shutdownNow")
  ExecutorService offerMessageExecutor() {
    return Executors.newSingleThreadExecutor();
  }

  private static RestClient client(String baseUrl, int readTimeoutMillis) {
    SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
    requests.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
    requests.setReadTimeout(readTimeoutMillis);
    return RestClient.builder().baseUrl(baseUrl).requestFactory(requests).build();
  }
}
