package com.example.travelad.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Component
public class GeoapifyQuota {
    static final List<Integer> PLACE_LIMITS = List.of(200, 100, 60);
    // One geocode, plus a conservative base credit and ceil(limit / 20) per places call.
    static final int REFRESH_CREDITS = 1 + PLACE_LIMITS.stream()
            .mapToInt(limit -> 1 + (limit + 19) / 20).sum();
    private static final int MAX_CREDITS = 2400;
    static final long WINDOW_MILLIS = Duration.ofHours(25).toMillis();
    private static final String KEY = "travelad:geoapify:reservations:v1";

    // Keep reservations in a rolling window, independent of the provider's reset timezone.
    // Redis time and atomic reservation make the budget shared by all server instances.
    private static final DefaultRedisScript<Long> RESERVE = new DefaultRedisScript<>("""
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local window = tonumber(ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
            local used = 0
            for _, member in ipairs(redis.call('ZRANGE', KEYS[1], 0, -1)) do
                local credits = tonumber(string.match(member, ':(%d+)$'))
                if not credits or credits < 1 then return 0 end
                used = used + credits
            end
            local cost = tonumber(string.match(ARGV[3], ':(%d+)$'))
            if not cost or cost < 1 or used + cost > tonumber(ARGV[1]) then return 0 end
            if redis.call('ZADD', KEYS[1], 'NX', now, ARGV[3]) ~= 1 then return 0 end
            redis.call('PEXPIRE', KEYS[1], window)
            return 1
            """, Long.class);

    private final RedisTemplate<String, String> redis;
    private final int creditLimit;
    private final String key;

    @Autowired
    public GeoapifyQuota(@Qualifier("redisTemplate") RedisTemplate<String, String> redis,
                         @Value("${travelad.geoapify.daily-credit-limit:2400}") int creditLimit) {
        this(redis, creditLimit, KEY);
    }

    GeoapifyQuota(RedisTemplate<String, String> redis, int creditLimit, String key) {
        if (creditLimit < 0 || creditLimit > MAX_CREDITS) {
            throw new IllegalArgumentException("Invalid Geoapify credit limit");
        }
        this.redis = redis;
        this.creditLimit = creditLimit;
        this.key = key;
    }

    public boolean reserveRefresh() {
        if (creditLimit < REFRESH_CREDITS) return false;
        try {
            Long result = redis.execute(RESERVE, List.of(key), Integer.toString(creditLimit),
                    Long.toString(WINDOW_MILLIS), UUID.randomUUID() + ":" + REFRESH_CREDITS);
            return Long.valueOf(1L).equals(result);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    public static final class Unavailable extends IllegalStateException {
        public Unavailable() {
            super("Attractions refresh budget unavailable");
        }
    }
}
