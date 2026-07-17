package com.sketchbook.sketchbook_backend.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sketchbook.sketchbook_backend.entity.Post;
import com.sketchbook.sketchbook_backend.entity.User;
import com.sketchbook.sketchbook_backend.repository.CommentRepository;
import com.sketchbook.sketchbook_backend.repository.LikeRepository;
import com.sketchbook.sketchbook_backend.repository.PostRepository;
import com.sketchbook.sketchbook_backend.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration-test")
@Testcontainers
class BackendFlowsIT {

    private static final String PASSWORD = "Password123!";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("sketchbook_test")
            .withUsername("sketchbook_test")
            .withPassword("sketchbook_test");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private LikeRepository likeRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.execute(
                "TRUNCATE TABLE comments, likes, posts, user_follows, user_avatar_colors, users CASCADE");
    }

    @Test
    void healthEndpointIsPublicAndReportsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void registrationAndLoginPersistUserAndIssueJwtCookie() throws Exception {
        Cookie registrationCookie = register("pixelartist", "artist@example.com");

        User savedUser = userRepository.findByEmail("artist@example.com").orElseThrow();
        assertThat(savedUser.getUsername()).isEqualTo("pixelartist");
        assertThat(savedUser.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, savedUser.getPasswordHash())).isTrue();
        assertThat(registrationCookie.isHttpOnly()).isTrue();

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", "artist@example.com",
                                "password", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("jwt"))
                .andExpect(cookie().httpOnly("jwt", true));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", "artist@example.com",
                                "password", "incorrect-password"))))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void authenticatedUserCanFollowAndUnfollowAnotherUser() throws Exception {
        Cookie followerCookie = register("follower", "follower@example.com");
        register("creator", "creator@example.com");
        User follower = userRepository.findByEmail("follower@example.com").orElseThrow();
        User creator = userRepository.findByEmail("creator@example.com").orElseThrow();

        mockMvc.perform(post("/api/follow/{userId}", creator.getId()).cookie(followerCookie))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/follow/{userId}/status", creator.getId()).cookie(followerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.following").value(true));

        User refreshedFollower = userRepository.findById(follower.getId()).orElseThrow();
        User refreshedCreator = userRepository.findById(creator.getId()).orElseThrow();
        assertThat(refreshedFollower.getFollowingCount()).isEqualTo(1);
        assertThat(refreshedCreator.getFollowerCount()).isEqualTo(1);

        mockMvc.perform(delete("/api/follow/{userId}", creator.getId()).cookie(followerCookie))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/follow/{userId}/status", creator.getId()).cookie(followerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.following").value(false));

        refreshedFollower = userRepository.findById(follower.getId()).orElseThrow();
        refreshedCreator = userRepository.findById(creator.getId()).orElseThrow();
        assertThat(refreshedFollower.getFollowingCount()).isZero();
        assertThat(refreshedCreator.getFollowerCount()).isZero();
    }

    @Test
    void authenticatedUserCanToggleLikeOnPost() throws Exception {
        register("author", "author@example.com");
        Cookie readerCookie = register("reader", "reader@example.com");
        User author = userRepository.findByEmail("author@example.com").orElseThrow();
        User reader = userRepository.findByEmail("reader@example.com").orElseThrow();
        Post post = savePost(author, "Likeable art");

        mockMvc.perform(post("/api/posts/{postId}/like", post.getId()).cookie(readerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(true));

        assertThat(likeRepository.existsByPostIdAndUserId(post.getId(), reader.getId())).isTrue();
        assertThat(postRepository.findById(post.getId()).orElseThrow().getLikeCount()).isEqualTo(1);

        mockMvc.perform(post("/api/posts/{postId}/like", post.getId()).cookie(readerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.liked").value(false));

        assertThat(likeRepository.existsByPostIdAndUserId(post.getId(), reader.getId())).isFalse();
        assertThat(postRepository.findById(post.getId()).orElseThrow().getLikeCount()).isZero();
    }

    @Test
    void authenticatedUserCanCreateAndReadComments() throws Exception {
        register("author", "author@example.com");
        Cookie commenterCookie = register("commenter", "commenter@example.com");
        User author = userRepository.findByEmail("author@example.com").orElseThrow();
        User commenter = userRepository.findByEmail("commenter@example.com").orElseThrow();
        Post post = savePost(author, "Commentable art");

        mockMvc.perform(post("/api/posts/{postId}/comment", post.getId())
                        .cookie(commenterCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "Great pixel art!"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.postId").value(post.getId().toString()))
                .andExpect(jsonPath("$.userId").value(commenter.getId().toString()))
                .andExpect(jsonPath("$.content").value("Great pixel art!"));

        assertThat(commentRepository.countByPost(post)).isEqualTo(1);
        assertThat(postRepository.findById(post.getId()).orElseThrow().getCommentCount()).isEqualTo(1);

        mockMvc.perform(get("/api/posts/{postId}/comments", post.getId()).cookie(commenterCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("Great pixel art!"));
    }

    @Test
    void commentValidationRejectsBlankAndOversizedContent() throws Exception {
        register("author", "author@example.com");
        Cookie commenterCookie = register("commenter", "commenter@example.com");
        User author = userRepository.findByEmail("author@example.com").orElseThrow();
        Post post = savePost(author, "Validated art");

        mockMvc.perform(post("/api/posts/{postId}/comment", post.getId())
                        .cookie(commenterCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", " "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.content").exists());

        mockMvc.perform(post("/api/posts/{postId}/comment", post.getId())
                        .cookie(commenterCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("content", "x".repeat(101)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.content").exists());

        assertThat(commentRepository.countByPost(post)).isZero();
    }

    private Cookie register(String username, String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "username", username,
                                "email", email,
                                "password", PASSWORD,
                                "confirmPassword", PASSWORD,
                                "avatarVariant", "beam",
                                "avatarColors", List.of("#112233", "#445566")))))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("jwt"))
                .andExpect(cookie().httpOnly("jwt", true))
                .andReturn();

        Cookie cookie = result.getResponse().getCookie("jwt");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private Post savePost(User author, String title) {
        Post post = new Post();
        post.setUser(author);
        post.setTitle(title);
        post.setPixelData("[[\"#000000\"]]");
        post.setImageUrl("https://example.com/pixel-art.png");
        return postRepository.saveAndFlush(post);
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}
