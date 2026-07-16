BEGIN;

CREATE TABLE users (
    id UUID PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    email VARCHAR(100) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'USER',
    avatar_variant VARCHAR(255),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    description VARCHAR(255),
    follower_count INTEGER NOT NULL DEFAULT 0,
    following_count INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE user_avatar_colors (
    user_id UUID NOT NULL,
    avatar_colors VARCHAR(255),
    CONSTRAINT fk_avatar_colors_user
        FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE user_follows (
    follower_id UUID NOT NULL,
    following_id UUID NOT NULL,
    PRIMARY KEY (follower_id, following_id),
    CONSTRAINT fk_user_follows_follower
        FOREIGN KEY (follower_id) REFERENCES users (id),
    CONSTRAINT fk_user_follows_following
        FOREIGN KEY (following_id) REFERENCES users (id),
    CONSTRAINT chk_user_follows_not_self
        CHECK (follower_id <> following_id)
);

CREATE TABLE posts (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    title VARCHAR(100) NOT NULL,
    pixel_data TEXT NOT NULL,
    image_url VARCHAR(255),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    like_count BIGINT NOT NULL DEFAULT 0,
    comment_count BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_posts_user
        FOREIGN KEY (user_id) REFERENCES users (id)
);

CREATE TABLE likes (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    post_id UUID NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_likes_user_post UNIQUE (user_id, post_id),
    CONSTRAINT fk_likes_user
        FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_likes_post
        FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE
);

CREATE TABLE comments (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    post_id UUID NOT NULL,
    text VARCHAR(500) NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_comments_user
        FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_comments_post
        FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE
);

CREATE INDEX idx_posts_user_created_at
    ON posts (user_id, created_at DESC);

CREATE INDEX idx_posts_created_at
    ON posts (created_at DESC);

CREATE INDEX idx_likes_post
    ON likes (post_id);

CREATE INDEX idx_comments_post_created_at
    ON comments (post_id, created_at DESC);

CREATE INDEX idx_user_follows_following
    ON user_follows (following_id);

COMMIT;
