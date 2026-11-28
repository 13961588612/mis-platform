package com.mis.org.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(OrgProperties.class)
public class OrgConfiguration {

    @Bean
    @Qualifier("plainRestClientBuilder")
    public RestClient.Builder plainRestClientBuilder() {
        return RestClient.builder();
    }

    /**
     * Must not mark plain builder as {@code @Primary}: unqualified {@code RestClient.Builder}
     * injection would then silently skip this {@code @LoadBalanced} bean and call {@code http://mis-iam}
     * without client-side LB (fails on bare-metal where the hostname is not in DNS).
     */
    @Bean
    @LoadBalanced
    @Primary
    public RestClient.Builder loadBalancedRestClientBuilder() {
        return RestClient.builder();
    }
}
