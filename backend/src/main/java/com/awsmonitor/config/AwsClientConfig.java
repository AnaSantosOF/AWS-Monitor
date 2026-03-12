package com.awsmonitor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.core.retry.backoff.FullJitterBackoffStrategy;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ecs.EcsClient;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.rds.RdsClient;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.sts.StsClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AWS SDK v2 client configuration.
 *
 * <p>Supports multiple credential providers in priority order:
 * <ol>
 *   <li>Explicit access key / secret (dev/test)
 *   <li>Environment variables (CI/CD)
 *   <li>EC2 instance profile / ECS task role (production)
 *   <li>Default credential chain (local developer setup)
 * </ol>
 *
 * <p>Each client is configured with:
 * <ul>
 *   <li>Exponential backoff with full jitter (AWS best practice)
 *   <li>Connection pooling via UrlConnectionHttpClient
 *   <li>Request/response timeouts
 * </ul>
 */
@Configuration
public class AwsClientConfig {

    @Value("${aws.region:us-east-1}")
    private String primaryRegion;

    @Value("${aws.access-key-id:#{null}}")
    private String accessKeyId;

    @Value("${aws.secret-access-key:#{null}}")
    private String secretAccessKey;

    @Value("${aws.role-arn:#{null}}")
    private String roleArn;

    @Value("${aws.regions:us-east-1,us-west-2,eu-west-1}")
    private List<String> monitoredRegions;

    /**
     * Credential provider chain — resolves in order until one succeeds.
     */
    @Bean
    public AwsCredentialsProvider awsCredentialsProvider() {
        var providers = new java.util.ArrayList<AwsCredentialsProvider>();

        if (accessKeyId != null && secretAccessKey != null) {
            providers.add(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(accessKeyId, secretAccessKey)));
        }

        providers.add(EnvironmentVariableCredentialsProvider.create());
        providers.add(SystemPropertyCredentialsProvider.create());
        providers.add(ProfileCredentialsProvider.create());
        providers.add(InstanceProfileCredentialsProvider.create());
        providers.add(ContainerCredentialsProvider.builder().build());

        return AwsCredentialsProviderChain.builder()
                .credentialsProviders(providers)
                .reuseLastProviderEnabled(true)
                .build();
    }

    /**
     * Shared retry policy with exponential back-off (jitter).
     * Prevents thundering herd on AWS API throttling.
     */
    private ClientOverrideConfiguration sharedOverrideConfig() {
        var retryPolicy = RetryPolicy.builder()
                .numRetries(3)
                .backoffStrategy(FullJitterBackoffStrategy.builder()
                        .baseDelay(Duration.ofMillis(200))
                        .maxBackoffTime(Duration.ofSeconds(10))
                        .build())
                .build();

        return ClientOverrideConfiguration.builder()
                .retryPolicy(retryPolicy)
                .apiCallTimeout(Duration.ofSeconds(30))
                .apiCallAttemptTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Bean
    public Ec2Client ec2Client(AwsCredentialsProvider credentialsProvider) {
        return Ec2Client.builder()
                .region(Region.of(primaryRegion))
                .credentialsProvider(credentialsProvider)
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(sharedOverrideConfig())
                .build();
    }

    @Bean
    public CloudWatchClient cloudWatchClient(AwsCredentialsProvider credentialsProvider) {
        return CloudWatchClient.builder()
                .region(Region.of(primaryRegion))
                .credentialsProvider(credentialsProvider)
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(sharedOverrideConfig())
                .build();
    }

    @Bean
    public RdsClient rdsClient(AwsCredentialsProvider credentialsProvider) {
        return RdsClient.builder()
                .region(Region.of(primaryRegion))
                .credentialsProvider(credentialsProvider)
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(sharedOverrideConfig())
                .build();
    }

    @Bean
    public S3Client s3Client(AwsCredentialsProvider credentialsProvider) {
        return S3Client.builder()
                .region(Region.of(primaryRegion))
                .credentialsProvider(credentialsProvider)
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(sharedOverrideConfig())
                .build();
    }

    @Bean
    public LambdaClient lambdaClient(AwsCredentialsProvider credentialsProvider) {
        return LambdaClient.builder()
                .region(Region.of(primaryRegion))
                .credentialsProvider(credentialsProvider)
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(sharedOverrideConfig())
                .build();
    }

    @Bean
    public EcsClient ecsClient(AwsCredentialsProvider credentialsProvider) {
        return EcsClient.builder()
                .region(Region.of(primaryRegion))
                .credentialsProvider(credentialsProvider)
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(sharedOverrideConfig())
                .build();
    }

    @Bean
    public StsClient stsClient(AwsCredentialsProvider credentialsProvider) {
        return StsClient.builder()
                .region(Region.of(primaryRegion))
                .credentialsProvider(credentialsProvider)
                .httpClient(UrlConnectionHttpClient.create())
                .overrideConfiguration(sharedOverrideConfig())
                .build();
    }

    @Bean
    public List<String> monitoredRegions() {
        return monitoredRegions;
    }
}
