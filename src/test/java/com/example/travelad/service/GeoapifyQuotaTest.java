package com.example.travelad.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GeoapifyQuotaTest {
    @SuppressWarnings("unchecked")
    private final RedisTemplate<String, String> redis = mock(RedisTemplate.class);

    @Test
    void reservesTheMaximumRefreshCost() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString(), anyString()))
                .thenReturn(1L);
        assertEquals(22, GeoapifyQuota.REFRESH_CREDITS);
        assertTrue(new GeoapifyQuota(redis, 2400).reserveRefresh());
        verify(redis).execute(any(RedisScript.class),
                eq(List.of("travelad:geoapify:reservations:v1")), eq("2400"),
                eq(Long.toString(Duration.ofHours(25).toMillis())), endsWith(":22"));
    }

    @Test
    void failsClosedWhenRedisCannotReserve() {
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString(), anyString()))
                .thenReturn(0L)
                .thenReturn((Long) null)
                .thenThrow(new RedisConnectionFailureException("Unavailable"));
        var quota = new GeoapifyQuota(redis, 2400);
        assertFalse(quota.reserveRefresh());
        assertFalse(quota.reserveRefresh());
        assertFalse(quota.reserveRefresh());
    }

    @Test
    void disabledBudgetDoesNotContactRedisAndRejectsUnsafeConfiguration() {
        assertFalse(new GeoapifyQuota(redis, 0).reserveRefresh());
        assertFalse(new GeoapifyQuota(redis, 21).reserveRefresh());
        assertThrows(IllegalArgumentException.class, () -> new GeoapifyQuota(redis, -1));
        assertThrows(IllegalArgumentException.class, () -> new GeoapifyQuota(redis, 2401));
        verifyNoInteractions(redis);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "TRAVELAD_REDIS_TEST_PORT", matches = "[0-9]+")
    void realRedisAtomicallySharesAndExpiresReservations() throws Exception {
        int port = Integer.parseInt(System.getenv("TRAVELAD_REDIS_TEST_PORT"));
        var config = new RedisStandaloneConfiguration("127.0.0.1", port);
        var client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofSeconds(3))
                .shutdownTimeout(Duration.ZERO).build();
        var factory = new LettuceConnectionFactory(config, client);
        factory.afterPropertiesSet();

        var local = new RedisTemplate<String, String>();
        local.setConnectionFactory(factory);
        local.setKeySerializer(new StringRedisSerializer());
        local.setValueSerializer(new StringRedisSerializer());
        local.afterPropertiesSet();

        String key = "travelad:test:geoapify:" + UUID.randomUUID();
        var first = new GeoapifyQuota(local, 44, key);
        var second = new GeoapifyQuota(local, 44, key);

        try {
            local.opsForZSet().add(key, "expired:22",
                    System.currentTimeMillis() - Duration.ofHours(26).toMillis());

            try (var executor = Executors.newFixedThreadPool(2)) {
                List<Callable<Boolean>> calls = List.of(
                        first::reserveRefresh, second::reserveRefresh,
                        first::reserveRefresh, second::reserveRefresh);
                int successes = 0;
                for (var result : executor.invokeAll(calls, 10, TimeUnit.SECONDS)) {
                    if (result.get()) successes++;
                }
                assertEquals(2, successes);
            }
            assertEquals(2L, local.opsForZSet().zCard(key));
            assertNull(local.opsForZSet().score(key, "expired:22"));
            assertTrue(local.getExpire(key, TimeUnit.SECONDS) > 0);
            assertFalse(first.reserveRefresh());
        } finally {
            try {
                local.delete(key);
            } finally {
                factory.destroy();
            }
        }
    }
}
