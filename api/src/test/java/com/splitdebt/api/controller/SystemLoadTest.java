package com.splitdebt.api.controller;

import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.service.GroupChatPushService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm thử chịu tải toàn hệ thống qua HTTP thật (Embedded Tomcat + Spring Security JWT + Controller + Service + JPA/DB)
 * với 2 mốc đồng thời: 500 concurrent users và 1.000 concurrent users.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SystemLoadTest {

    @LocalServerPort
    private int port;

    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;

    @MockBean private FcmPushService fcmPushService;
    @MockBean private GroupChatPushService groupChatPushService;

    private String baseUrl;
    private String jwtToken;
    private Long groupId;

    @BeforeEach
    void setUp() {
        baseUrl = "http://localhost:" + port;
        String email = "load-" + UUID.randomUUID() + "@test.local";
        User u = users.save(User.builder()
                .email(email)
                .fullName("Load Tester")
                .passwordHash(passwordEncoder.encode("Pass1234!"))
                .build());
        consentService.recordRegistration(
                u,
                new RegisterConsentsDto(legalProperties.getTermsVersion(), legalProperties.getPrivacyVersion(), true),
                "android", "1.0.0");

        Group g = groups.save(Group.builder()
                .name("Load Test Group")
                .inviteCode("LT" + UUID.randomUUID().toString().substring(0, 6))
                .owner(u)
                .build());
        groupMembers.save(GroupMember.builder()
                .group(g)
                .user(u)
                .role(GroupRole.OWNER)
                .status(GroupMemberStatus.ACTIVE)
                .build());

        groupId = g.getId();
        jwtToken = jwtUtils.generateJwtToken(email);
    }

    @Test
    void systemLoad_500And1000ConcurrentUsers() throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        // Warmup JVM & Tomcat worker pool + Hibernate query plan
        for (int i = 0; i < 10; i++) {
            HttpRequest warmup = HttpRequest.newBuilder(URI.create(baseUrl + "/api/groups"))
                    .header("Authorization", "Bearer " + jwtToken)
                    .GET().build();
            client.send(warmup, HttpResponse.BodyHandlers.discarding());
        }

        LoadResult r500 = runConcurrentBurst(client, 500);
        LoadResult r1000 = runConcurrentBurst(client, 1000);

        System.out.printf(
                "SYSTEM_LOAD_500 users=500 wallMs=%d rps=%.1f ok=%d/%d fail=%d p50Ms=%d p95Ms=%d p99Ms=%d%n",
                r500.wallMs, r500.rps, r500.ok, r500.total, r500.fail, r500.p50Ms, r500.p95Ms, r500.p99Ms);
        System.out.printf(
                "SYSTEM_LOAD_1000 users=1000 wallMs=%d rps=%.1f ok=%d/%d fail=%d p50Ms=%d p95Ms=%d p99Ms=%d%n",
                r1000.wallMs, r1000.rps, r1000.ok, r1000.total, r1000.fail, r1000.p50Ms, r1000.p95Ms, r1000.p99Ms);

        assertEquals(0, r500.fail, "Expected 0 failed requests at 500 concurrent users");
        assertEquals(0, r1000.fail, "Expected 0 failed requests at 1000 concurrent users");
    }

    private LoadResult runConcurrentBurst(HttpClient client, int usersCount) throws Exception {
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        CountDownLatch ready = new CountDownLatch(usersCount);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<Long>> futures = new ArrayList<>(usersCount);
        AtomicInteger okCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        for (int i = 0; i < usersCount; i++) {
            final int idx = i;
            futures.add(executor.submit(() -> {
                ready.countDown();
                startGate.await();
                long t0 = System.nanoTime();
                try {
                    HttpRequest req = buildRealisticRequest(idx);
                    HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
                    if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                        okCount.incrementAndGet();
                    } else {
                        failCount.incrementAndGet();
                    }
                } catch (Exception ex) {
                    failCount.incrementAndGet();
                }
                return (System.nanoTime() - t0) / 1_000_000L;
            }));
        }

        ready.await();
        long wallStart = System.nanoTime();
        startGate.countDown();

        List<Long> latenciesMs = new ArrayList<>(usersCount);
        for (Future<Long> f : futures) {
            latenciesMs.add(f.get());
        }
        executor.shutdown();
        long wallMs = Math.max(1L, (System.nanoTime() - wallStart) / 1_000_000L);

        Collections.sort(latenciesMs);
        double rps = (usersCount * 1000.0) / wallMs;
        long p50 = latenciesMs.get((int) (usersCount * 0.50));
        long p95 = latenciesMs.get((int) (usersCount * 0.95));
        long p99 = latenciesMs.get((int) (usersCount * 0.99));
        return new LoadResult(usersCount, wallMs, rps, okCount.get(), failCount.get(), p50, p95, p99);
    }

    private HttpRequest buildRealisticRequest(int idx) {
        int bucket = idx % 10;
        if (bucket < 2) {
            return HttpRequest.newBuilder(URI.create(baseUrl + "/api/health"))
                    .timeout(Duration.ofSeconds(15))
                    .GET().build();
        } else if (bucket < 5) {
            return HttpRequest.newBuilder(URI.create(baseUrl + "/api/groups"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + jwtToken)
                    .GET().build();
        } else if (bucket < 7) {
            return HttpRequest.newBuilder(URI.create(baseUrl + "/api/groups/" + groupId))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + jwtToken)
                    .GET().build();
        } else if (bucket < 9) {
            return HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/expenses/group/" + groupId))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + jwtToken)
                    .GET().build();
        } else {
            return HttpRequest.newBuilder(URI.create(baseUrl + "/api/groups/" + groupId + "/messages"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + jwtToken)
                    .GET().build();
        }
    }

    private record LoadResult(
            int total, long wallMs, double rps, int ok, int fail, long p50Ms, long p95Ms, long p99Ms
    ) {}
}
