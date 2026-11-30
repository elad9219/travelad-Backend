package com.example.travelad.service;

import com.example.travelad.dto.WeatherDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

@Component
public class WeatherProtection {

    private static final int MAX_MONTHLY_LIMIT = 20_000;
    private static final int MAX_IN_FLIGHT = 6;
    private static final long TTL_NANOS = TimeUnit.MINUTES.toNanos(10);

    private static final DefaultRedisScript<Long> RESERVE =
            new DefaultRedisScript<>("""
                    local used = tonumber(redis.call('GET', KEYS[1]) or '0')
                    if not used or used < 0 or used >= tonumber(ARGV[1]) then
                        return 0
                    end
                    redis.call('INCR', KEYS[1])
                    redis.call('EXPIREAT', KEYS[1], ARGV[2])
                    return 1
                    """, Long.class);

    private final RedisTemplate<String, String> redis;
    private final int monthlyLimit;
    private final Clock clock;
    private final LongSupplier ticker;
    private final int maxEntries;
    private final String keyPrefix;

    private final Object lock = new Object();

    private final LinkedHashMap<String, Entry> cache =
            new LinkedHashMap<>(16, 0.75f, true);

    private final Map<String, CompletableFuture<WeatherDto>> inFlight =
            new HashMap<>();

    @Autowired
    public WeatherProtection(
            @Qualifier("redisTemplate") RedisTemplate<String, String> redis,
            @Value("${travelad.weather.monthly-limit:20000}") int monthlyLimit) {

        this(redis, monthlyLimit, Clock.systemUTC(), System::nanoTime, 256);
    }

    WeatherProtection(RedisTemplate<String, String> redis,
                      int monthlyLimit,
                      Clock clock,
                      LongSupplier ticker,
                      int maxEntries) {

        this(redis, monthlyLimit, clock, ticker, maxEntries,
                "travelad:weather:requests:");
    }

    WeatherProtection(RedisTemplate<String, String> redis,
                      int monthlyLimit,
                      Clock clock,
                      LongSupplier ticker,
                      int maxEntries,
                      String keyPrefix) {

        if (monthlyLimit < 1
                || monthlyLimit > MAX_MONTHLY_LIMIT
                || maxEntries < 1) {
            throw new IllegalArgumentException(
                    "Invalid weather protection limits");
        }

        this.redis = redis;
        this.monthlyLimit = monthlyLimit;
        this.clock = clock.withZone(ZoneOffset.UTC);
        this.ticker = ticker;
        this.maxEntries = maxEntries;
        this.keyPrefix = keyPrefix;
    }

    public WeatherDto getOrLoad(String city, Supplier<WeatherDto> loader) {
        CompletableFuture<WeatherDto> pending;
        boolean leader;

        synchronized (lock) {
            Entry entry = cache.get(city);

            if (entry != null) {
                if (ticker.getAsLong() - entry.storedAt() < TTL_NANOS) {
                    return copy(entry.value());
                }

                cache.remove(city);
            }

            pending = inFlight.get(city);
            leader = pending == null;

            if (leader) {
                if (inFlight.size() >= MAX_IN_FLIGHT) {
                    throw unavailable();
                }

                pending = new CompletableFuture<>();
                inFlight.put(city, pending);
            }
        }

        if (!leader) {
            return copy(await(pending));
        }

        try {
            reserve();

            WeatherDto value =
                    copy(Objects.requireNonNull(loader.get()));

            synchronized (lock) {
                cache.put(city, new Entry(value, ticker.getAsLong()));

                while (cache.size() > maxEntries) {
                    cache.pollFirstEntry();
                }
            }

            pending.complete(value);

            return copy(value);

        } catch (RuntimeException | Error failure) {
            pending.completeExceptionally(failure);
            throw failure;

        } finally {
            synchronized (lock) {
                inFlight.remove(city, pending);
            }
        }
    }

    private void reserve() {
        YearMonth month = YearMonth.now(clock);
        String key = keyPrefix + month;

        long expires = month.plusMonths(1)
                .atDay(2)
                .atStartOfDay(ZoneOffset.UTC)
                .toEpochSecond();

        Long reserved;

        try {
            reserved = redis.execute(
                    RESERVE,
                    List.of(key),
                    Integer.toString(monthlyLimit),
                    Long.toString(expires)
            );
        } catch (RuntimeException failure) {
            throw unavailable();
        }

        if (!Long.valueOf(1L).equals(reserved)) {
            throw unavailable();
        }
    }

    private WeatherDto await(CompletableFuture<WeatherDto> pending) {
        try {
            return pending.get(20, TimeUnit.SECONDS);

        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw unavailable();

        } catch (TimeoutException failure) {
            throw unavailable();

        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }

            if (failure.getCause() instanceof Error error) {
                throw error;
            }

            throw unavailable();
        }
    }

    private static WeatherDto copy(WeatherDto original) {
        WeatherDto value = new WeatherDto();

        value.setCity(original.getCity());
        value.setRegion(original.getRegion());
        value.setCountry(original.getCountry());
        value.setTemperatureC(original.getTemperatureC());
        value.setTemperatureF(original.getTemperatureF());
        value.setCondition(original.getCondition());
        value.setConditionIcon(original.getConditionIcon());
        value.setWindSpeedKph(original.getWindSpeedKph());
        value.setHumidity(original.getHumidity());
        value.setLastUpdated(original.getLastUpdated());

        return value;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Weather request unavailable"
        );
    }

    private record Entry(WeatherDto value, long storedAt) {}
}