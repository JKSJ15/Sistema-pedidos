package com.example.orderservice.config;

import com.example.orderservice.dto.PageResponse;
import com.example.orderservice.dto.ProdutoResponse;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;

import java.time.Duration;

/**
 * Cache do catálogo de produtos no Redis.
 * <p>
 * A ordem HIGHEST_PRECEDENCE deixa o cache "por fora" da transação: a invalidação
 * só acontece depois do commit, e não acontece se houver rollback.
 */
@Configuration
@EnableCaching(order = Ordered.HIGHEST_PRECEDENCE)
public class CacheConfig implements CachingConfigurer {

    /** Um produto, por ID. */
    public static final String PRODUTO = "produto";
    /** Páginas da listagem. */
    public static final String PRODUTOS = "produtos";

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory,
                                          ObjectMapper objectMapper,
                                          @Value("${app.cache.ttl}") Duration ttl) {
        JavaType produto = objectMapper.constructType(ProdutoResponse.class);
        JavaType pagina = objectMapper.getTypeFactory()
                .constructParametricType(PageResponse.class, ProdutoResponse.class);

        // SCAN em vez de KEYS para limpar um cache sem bloquear o Redis
        RedisCacheWriter writer = RedisCacheWriter.nonLockingRedisCacheWriter(
                connectionFactory, BatchStrategies.scan(1000));

        return RedisCacheManager.builder(writer)
                .withCacheConfiguration(PRODUTO, configuracao(ttl, objectMapper, produto))
                .withCacheConfiguration(PRODUTOS, configuracao(ttl, objectMapper, pagina))
                .disableCreateOnMissingCache()
                .build();
    }

    /** Falha no Redis vira aviso no log e a requisição segue pelo banco. */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler();
    }

    private static RedisCacheConfiguration configuracao(Duration ttl, ObjectMapper mapper, JavaType tipo) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(ttl)
                .disableCachingNullValues()
                // Mude a versão se o formato dos DTOs mudar
                .prefixCacheNameWith("order-service:v1:")
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new Jackson2JsonRedisSerializer<>(mapper, tipo)));
    }
}
