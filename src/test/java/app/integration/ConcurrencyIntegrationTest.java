package app.integration;

import app.model.Game;
import app.model.GamingSession;
import app.model.Role;
import app.model.SessionStatus;
import app.model.SubscriptionTier;
import app.model.User;
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("Multi-User Concurrency Integration Tests (PostgreSQL 18)")
class ConcurrencyIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private GamingSessionRepository sessionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanUp() {
        sessionRepository.deleteAll();
        gameRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    @DisplayName("Requirement 5: Concurrent duplicate registrations allow strictly one user creation")
    void shouldHandleConcurrentDuplicateRegistrationsSafely() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            String emailVariant = (idx % 2 == 0) ? "RaceUser@Example.com" : "raceuser@example.com";
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"User " + idx + "\",\"email\":\"" + emailVariant + "\",\"password\":\"Pass1234!\"}"))
                        .andReturn();
                return res.getResponse().getStatus();
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        int createdCount = 0;
        int conflictCount = 0;
        for (Future<Integer> f : futures) {
            int status = f.get(15, TimeUnit.SECONDS);
            if (status == 201) {
                createdCount++;
            } else if (status == 409) {
                conflictCount++;
            } else {
                fail("Unexpected status code during concurrent registration: " + status);
            }
        }
        pool.shutdownNow();

        assertEquals(1, createdCount, "Strictly one registration must succeed");
        assertEquals(threads - 1, conflictCount, "All other duplicate registrations must return 409 Conflict");
        assertEquals(1, userRepository.count());
    }

    @Test
    @DisplayName("Requirement 5: Concurrent multi-user session starts strictly respect game maxSlots without overbooking")
    void shouldEnforceGameMaxSlotsUnderConcurrentMultiUserRequests() throws Exception {
        int userCount = 10;
        int maxSlots = 2;
        Game scarceGame = gameRepository.save(new Game(null, "Scarce Arena", "Shooter", SubscriptionTier.BASIC, maxSlots));

        String encodedPass = passwordEncoder.encode("Player123!");
        List<User> players = new ArrayList<>();
        for (int i = 1; i <= userCount; i++) {
            players.add(userRepository.save(new User(
                    null, "Player " + i, "player" + i + "@example.com",
                    SubscriptionTier.BASIC, encodedPass, Role.USER
            )));
        }

        ExecutorService pool = Executors.newFixedThreadPool(userCount);
        CountDownLatch ready = new CountDownLatch(userCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (User player : players) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/sessions")
                                .with(httpBasic(player.getEmail(), "Player123!"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"gameId\":" + scarceGame.getId() + ",\"resolution\":1080}"))
                        .andReturn();
                return res.getResponse().getStatus();
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        int createdCount = 0;
        int conflictCount = 0;
        for (Future<Integer> f : futures) {
            int status = f.get(15, TimeUnit.SECONDS);
            if (status == 201) {
                createdCount++;
            } else if (status == 409) {
                conflictCount++;
            } else {
                fail("Unexpected status code during concurrent session launch: " + status);
            }
        }
        pool.shutdownNow();

        assertEquals(maxSlots, createdCount, "Strictly maxSlots users may start a session");
        assertEquals(userCount - maxSlots, conflictCount, "Remaining users must receive 409 Conflict");
        assertEquals(maxSlots, sessionRepository.countActiveOrPausedSessionsByGameId(scarceGame.getId()));
    }

    @Test
    @DisplayName("Requirement 5: Parallel requests from distinct users preserve strict SecurityContext and data isolation")
    void shouldIsolateConcurrentMultiUserReadsAndUpdates() throws Exception {
        int userCount = 6;
        Game game = gameRepository.save(new Game(null, "Concurrent Game", "RPG", SubscriptionTier.BASIC, 20));
        String encodedPass = passwordEncoder.encode("UserPass123!");

        List<User> users = new ArrayList<>();
        List<GamingSession> sessions = new ArrayList<>();
        for (int i = 1; i <= userCount; i++) {
            User u = userRepository.save(new User(
                    null, "Gamer " + i, "gamer" + i + "@example.com",
                    SubscriptionTier.BASIC, encodedPass, Role.USER
            ));
            users.add(u);
            sessions.add(sessionRepository.save(
                    new GamingSession(null, u, game, Instant.now(), null, 720, SessionStatus.ACTIVE)
            ));
        }

        ExecutorService pool = Executors.newFixedThreadPool(userCount);
        CountDownLatch ready = new CountDownLatch(userCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>();

        for (int i = 0; i < userCount; i++) {
            final User user = users.get(i);
            final GamingSession ownSession = sessions.get(i);
            final String expectedNote = "Note-by-" + user.getId();

            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);

                // Update own session
                MvcResult updateRes = mockMvc.perform(put("/sessions/" + ownSession.getId())
                                .with(httpBasic(user.getEmail(), "UserPass123!"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"resolution\":1080,\"notes\":\"" + expectedNote + "\"}"))
                        .andReturn();
                assertEquals(200, updateRes.getResponse().getStatus());

                // Read own sessions list and verify zero cross-user leakage
                MvcResult listRes = mockMvc.perform(get("/sessions")
                                .with(httpBasic(user.getEmail(), "UserPass123!")))
                        .andReturn();
                assertEquals(200, listRes.getResponse().getStatus());

                JsonNode arr = objectMapper.readTree(listRes.getResponse().getContentAsString());
                assertEquals(1, arr.size(), "Each user must see strictly their own session");
                assertEquals(user.getId().longValue(), arr.get(0).get("userId").asLong());
                assertEquals(expectedNote, arr.get(0).get("notes").asText());
                return null;
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        for (Future<Void> f : futures) {
            f.get(15, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
    }

    @Test
    @DisplayName("Requirement 5: Same user launching parallel sessions across distinct games respects concurrent session limit")
    void shouldEnforceUserConcurrentSessionLimitUnderParallelRequests() throws Exception {
        int gameCount = 5;
        User basicUser = userRepository.save(new User(
                null, "Single Slot Player", "single@example.com",
                SubscriptionTier.BASIC, passwordEncoder.encode("Pass1234!"), Role.USER
        ));

        List<Game> games = new ArrayList<>();
        for (int i = 1; i <= gameCount; i++) {
            games.add(gameRepository.save(new Game(null, "Parallel Game " + i, "Action", SubscriptionTier.BASIC, 10)));
        }

        ExecutorService pool = Executors.newFixedThreadPool(gameCount);
        CountDownLatch ready = new CountDownLatch(gameCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (Game game : games) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                MvcResult res = mockMvc.perform(post("/sessions")
                                .with(httpBasic(basicUser.getEmail(), "Pass1234!"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"gameId\":" + game.getId() + ",\"resolution\":1080}"))
                        .andReturn();
                return res.getResponse().getStatus();
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();

        int createdCount = 0;
        int conflictCount = 0;
        for (Future<Integer> f : futures) {
            int status = f.get(15, TimeUnit.SECONDS);
            if (status == 201) {
                createdCount++;
            } else if (status == 409) {
                conflictCount++;
            } else {
                fail("Unexpected status code during parallel user session launches: " + status);
            }
        }
        pool.shutdownNow();

        assertEquals(1, createdCount, "BASIC user must be allowed strictly 1 concurrent session");
        assertEquals(gameCount - 1, conflictCount, "Remaining concurrent requests must receive 409 Conflict");
        assertEquals(1, sessionRepository.countActiveOrPausedSessionsByUserId(basicUser.getId()));
    }
}
