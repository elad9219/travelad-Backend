package com.example.travelad.service;

import com.example.travelad.dto.WeatherDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WeatherProtectionTest {

    private static final Instant NOVEMBER =
            Instant.parse("2026-11-30T23:59:59Z");

    private static final String KEY =
            "travelad:weather:requests:2026-11";

    private static final String EXPIRY = Long.toString(
            Instant.parse("2026-12-02T00:00:00Z").getEpochSecond());

    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, String> redis =
            mock(RedisTemplate.class);

    private final AtomicLong ticker = new AtomicLong();

    @BeforeEach
    void allowReservations() {
        when(redis.execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                anyString()
        )).thenReturn(1L);
    }

    @Test
    void reusesSuccessfulResultsUntilExpiryWithoutSpendingMoreQuota() {
        var protection = protection(NOVEMBER, 2);
        var calls = new AtomicInteger();

        Supplier<WeatherDto> load =
                () -> weather("Paris " + calls.incrementAndGet());

        var first = protection.getOrLoad("Paris, France", load);
        first.setCity("Changed by caller");

        ticker.set(TimeUnit.MINUTES.toNanos(10) - 1);

        assertEquals(
                "Paris 1",
                protection.getOrLoad("Paris, France", load).getCity()
        );

        verify(redis).execute(
                any(RedisScript.class),
                eq(List.of(KEY)),
                eq("2"),
                eq(EXPIRY)
        );

        ticker.incrementAndGet();

        assertEquals(
                "Paris 2",
                protection.getOrLoad("Paris, France", load).getCity()
        );

        assertEquals(2, calls.get());

        verify(redis, times(2)).execute(
                any(RedisScript.class),
                eq(List.of(KEY)),
                eq("2"),
                eq(EXPIRY)
        );
    }

    @Test
    void preservesQualifiedLocationsAndEvictsLeastRecentlyUsedEntries() {
        var protection = protection(NOVEMBER, 2);

        protection.getOrLoad("Paris, France", () -> weather("France"));

        protection.getOrLoad("Paris, Texas, United States",
                () -> weather("Texas"));

        assertEquals("France",
                protection.getOrLoad("Paris, France",
                        () -> fail("Cache miss")).getCity());

        protection.getOrLoad("London", () -> weather("London"));

        assertEquals("France",
                protection.getOrLoad("Paris, France",
                        () -> fail("Cache miss")).getCity());

        assertEquals("Reloaded Texas",
                protection.getOrLoad("Paris, Texas, United States",
                        () -> weather("Reloaded Texas")).getCity());

        verify(redis, times(4)).execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                anyString()
        );
    }

    @Test
    void concurrentRequestsReuseOneLoadAndDoNotBlockDifferentCities()
            throws Exception {

        var protection = protection(NOVEMBER, 3);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        var calls = new AtomicInteger();

        Supplier<WeatherDto> load = () -> {
            calls.incrementAndGet();
            entered.countDown();
            waitFor(release);
            return weather("Paris");
        };

        try (var executor = Executors.newFixedThreadPool(3)) {
            try {
                var first = executor.submit(
                        () -> protection.getOrLoad("Paris", load));

                waitFor(entered);

                var second = executor.submit(() -> {
                    secondStarted.countDown();
                    return protection.getOrLoad("Paris", load);
                });

                waitFor(secondStarted);

                var another = executor.submit(
                        () -> protection.getOrLoad(
                                "London", () -> weather("London")));

                assertEquals(
                        "London",
                        another.get(5, TimeUnit.SECONDS).getCity()
                );

                assertFalse(second.isDone());

                release.countDown();

                assertEquals("Paris",
                        first.get(5, TimeUnit.SECONDS).getCity());

                assertEquals("Paris",
                        second.get(5, TimeUnit.SECONDS).getCity());

                assertEquals(1, calls.get());

            } finally {
                release.countDown();
            }
        }

        verify(redis, times(2)).execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                anyString()
        );
    }

    @Test
    void failedLoadsAreNotCachedAndCanRecoverOnTheNextRequest() {
        var protection = protection(NOVEMBER, 2);

        assertThrows(IllegalStateException.class,
                () -> protection.getOrLoad("Paris", () -> {
                    throw new IllegalStateException("Failed");
                }));

        assertEquals("Paris",
                protection.getOrLoad(
                        "Paris", () -> weather("Paris")).getCity());

        verify(redis, times(2)).execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                anyString()
        );
    }

    @Test
    void exhaustedOrUnavailableQuotaStopsProviderCallsButKeepsFreshCache() {
        var protection = protection(NOVEMBER, 2);

        protection.getOrLoad("Paris", () -> weather("Paris"));

        when(redis.execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                anyString()
        )).thenReturn(0L)
                .thenReturn((Long) null)
                .thenThrow(new RedisConnectionFailureException("Redis offline"));

        for (int i = 0; i < 3; i++) {
            var error = assertThrows(ResponseStatusException.class,
                    () -> protection.getOrLoad(
                            "London",
                            () -> fail("Provider must not be called")));

            assertEquals(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    error.getStatusCode()
            );
        }

        assertEquals("Paris",
                protection.getOrLoad("Paris",
                        () -> fail("Cache miss")).getCity());

        verify(redis, times(4)).execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                anyString()
        );
    }

    @Test
    void reservationsUseUtcCalendarMonths() {
        protection(NOVEMBER, 2)
                .getOrLoad("Paris", () -> weather("Paris"));

        protection(NOVEMBER.plusSeconds(1), 2)
                .getOrLoad("Paris", () -> weather("Paris"));

        verify(redis).execute(
                any(RedisScript.class),
                eq(List.of(KEY)),
                eq("2"),
                eq(EXPIRY)
        );

        verify(redis).execute(
                any(RedisScript.class),
                eq(List.of("travelad:weather:requests:2026-12")),
                eq("2"),
                eq(Long.toString(
                        Instant.parse("2027-01-02T00:00:00Z")
                                .getEpochSecond()))
        );
    }

    @Test
    void actualWeatherServiceUsesProtectionAndValidatesBeforeCaching() {
        var protection = protection(NOVEMBER, 2);
        var http = mock(RestTemplate.class);

        var service = new WeatherService(
                http,
                "test-key",
                "https://api.weatherapi.com/v1",
                protection
        );

        when(http.getForObject(any(URI.class), eq(String.class)))
                .thenReturn("{}", """
                        {"location":{"name":"Paris","country":"France"},
                         "current":{
                           "temp_c":20,
                           "temp_f":68,
                           "wind_kph":10,
                           "humidity":50,
                           "last_updated":"2026-11-30 12:00",
                           "condition":{"text":"Sunny"}
                         }}
                        """);

        assertThrows(
                com.example.travelad.exceptions.ExternalApiException.class,
                () -> service.getWeatherByCity("Paris, France")
        );

        assertEquals("Paris",
                service.getWeatherByCity("Paris, France").getCity());

        assertEquals("Paris",
                service.getWeatherByCity("  Paris, France  ").getCity());

        verify(http, times(2))
                .getForObject(any(URI.class), eq(String.class));

        verify(redis, times(2)).execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                anyString()
        );
    }

    @Test
    @EnabledIfEnvironmentVariable(
            named = "TRAVELAD_REDIS_TEST_PORT",
            matches = "[0-9]+")
    void realRedisSharesQuotaAcrossServiceInstances() {
        int port = Integer.parseInt(
                System.getenv("TRAVELAD_REDIS_TEST_PORT"));

        var config = new RedisStandaloneConfiguration("127.0.0.1", port);

        var client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofSeconds(3))
                .shutdownTimeout(Duration.ZERO)
                .build();

        var factory = new LettuceConnectionFactory(config, client);
        factory.afterPropertiesSet();

        var localRedis = new RedisTemplate<String, String>();

        localRedis.setConnectionFactory(factory);
        localRedis.setKeySerializer(new StringRedisSerializer());
        localRedis.setValueSerializer(new StringRedisSerializer());
        localRedis.afterPropertiesSet();

        Clock now = Clock.fixed(Instant.now(), ZoneOffset.UTC);

        String prefix =
                "travelad:test:weather:" + UUID.randomUUID() + ":";

        String key = prefix + YearMonth.now(now);

        var first = new WeatherProtection(
                localRedis, 2, now, System::nanoTime, 2, prefix);

        var second = new WeatherProtection(
                localRedis, 2, now, System::nanoTime, 2, prefix);

        try {
            first.getOrLoad("Paris", () -> weather("Paris"));
            second.getOrLoad("London", () -> weather("London"));

            assertEquals("2", localRedis.opsForValue().get(key));

            assertThrows(ResponseStatusException.class,
                    () -> first.getOrLoad("Rome",
                            () -> fail("Provider must not be called")));

            assertEquals("2", localRedis.opsForValue().get(key));

            assertTrue(localRedis.getExpire(key, TimeUnit.SECONDS) > 0);

            assertEquals("Paris",
                    first.getOrLoad("Paris",
                            () -> fail("Cache miss")).getCity());

        } finally {
            try {
                localRedis.delete(key);
            } finally {
                factory.destroy();
            }
        }
    }

    private WeatherProtection protection(Instant instant, int maxEntries) {
        return new WeatherProtection(
                redis,
                2,
                Clock.fixed(instant, ZoneOffset.UTC),
                ticker::get,
                maxEntries
        );
    }

    private static WeatherDto weather(String city) {
        var dto = new WeatherDto();

        dto.setCity(city);

        return dto;
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));

        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }
}