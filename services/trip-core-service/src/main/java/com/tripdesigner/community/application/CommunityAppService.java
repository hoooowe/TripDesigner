package com.tripdesigner.community.application;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.PageResult;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.community.api.dto.CreateCommentRequest;
import com.tripdesigner.community.api.dto.CreatePostRequest;
import com.tripdesigner.community.api.dto.UpdatePostRequest;
import com.tripdesigner.community.api.vo.CommunityCommentVo;
import com.tripdesigner.community.api.vo.CommunityPostVo;
import com.tripdesigner.community.domain.*;
import com.tripdesigner.user.domain.UserDirectory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 旅行社区应用服务。
 *
 * 编排帖子、评论、点赞、收藏的业务用例。
 * 所有面向用户的操作均要求认证；列表/详情读取公开访问（在 SecurityConfig 配置）。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CommunityAppService {

    private final CommunityPostRepository postRepository;
    private final CommunityCommentRepository commentRepository;
    private final CommunityLikeRepository likeRepository;
    private final CommunityFavoriteRepository favoriteRepository;
    private final UserDirectory userDirectory;

    // ========== 帖子 ==========

    @Transactional
    public CommunityPostVo createPost(CreatePostRequest req) {
        UserContext ctx = requireAuth();
        CommunityPost post = CommunityPost.create(
                ctx.userId(), req.getTitle(), req.getContent(),
                req.getDestination(), req.getTags(), req.getMediaUrls());
        CommunityPost saved = postRepository.save(post);
        return toPostVo(saved, ctx.userId());
    }

    @Transactional(readOnly = true)
    public PageResult<CommunityPostVo> listPosts(int page, int size) {
        Long currentUserId = currentUserIdOrNull();
        List<CommunityPost> posts = postRepository.findAll(page, size);
        List<CommunityPostVo> vos = toPostVos(posts, currentUserId);
        return new PageResult<>(page, size, postRepository.count(), vos);
    }

    @Transactional(readOnly = true)
    public List<CommunityPostVo> listHotPosts(int limit) {
        Long currentUserId = currentUserIdOrNull();
        return toPostVos(postRepository.findHot(limit), currentUserId);
    }

    @Transactional(readOnly = true)
    public List<CommunityPostVo> listByDestination(String destination, int page, int size) {
        Long currentUserId = currentUserIdOrNull();
        return toPostVos(postRepository.findByDestination(destination, page, size), currentUserId);
    }

    @Transactional(readOnly = true)
    public List<CommunityPostVo> listMyPosts() {
        UserContext ctx = requireAuth();
        return toPostVos(postRepository.findByUserId(ctx.userId()), ctx.userId());
    }

    @Transactional(readOnly = true)
    public List<CommunityPostVo> listMyFavorites() {
        UserContext ctx = requireAuth();
        List<Long> postIds = favoriteRepository.findByUserId(ctx.userId()).stream()
                .map(CommunityFavorite::getPostId).toList();
        Map<Long, CommunityPost> byId = postRepository.findByIds(postIds).stream()
                .collect(Collectors.toMap(CommunityPost::getId, p -> p));
        return toPostVos(postIds.stream().map(byId::get).filter(Objects::nonNull).toList(), ctx.userId());
    }

    @Transactional
    public CommunityPostVo getPost(Long id) {
        Long currentUserId = currentUserIdOrNull();
        loadPost(id);
        postRepository.incrementViewCount(id);
        CommunityPost viewed = loadPost(id);
        return toPostVo(viewed, currentUserId);
    }

    @Transactional
    public CommunityPostVo updatePost(Long id, UpdatePostRequest req) {
        UserContext ctx = requireAuth();
        CommunityPost post = loadOwnedPost(id, ctx.userId());
        CommunityPost updated = post.withUpdatedFields(
                req.getTitle(), req.getContent(), req.getDestination(), req.getTags(), req.getMediaUrls());
        CommunityPost saved = postRepository.save(updated);
        return toPostVo(saved, ctx.userId());
    }

    @Transactional
    public void deletePost(Long id) {
        UserContext ctx = requireAuth();
        CommunityPost post = loadOwnedPost(id, ctx.userId());
        postRepository.deleteById(post.getId());
    }

    // ========== 评论 ==========

    @Transactional
    public CommunityCommentVo createComment(Long postId, CreateCommentRequest req) {
        UserContext ctx = requireAuth();
        CommunityPost post = loadPost(postId);
        CommunityComment comment = CommunityComment.create(postId, ctx.userId(), req.getParentId(), req.getContent());
        CommunityComment saved = commentRepository.save(comment);

        // 增加帖子评论数
        postRepository.adjustCommentCount(postId, 1);

        String authorEmail = userEmail(ctx.userId()).orElse("");
        boolean likedByMe = false;
        return CommunityCommentVo.from(saved, authorEmail, likedByMe, List.of());
    }

    @Transactional(readOnly = true)
    public List<CommunityCommentVo> listComments(Long postId) {
        Long currentUserId = currentUserIdOrNull();
        List<CommunityComment> all = commentRepository.findByPostId(postId);
        // 构建两层结构：顶层评论 + 回复
        Map<Long, List<CommunityComment>> byParent = all.stream()
                .filter(c -> c.getParentId() != null)
                .collect(Collectors.groupingBy(CommunityComment::getParentId));
        Set<Long> likedCommentIds = currentUserId == null ? Set.of()
                : likeRepository.findExistingTargets(currentUserId,
                        all.stream().map(CommunityComment::getId).toList(), LikeTargetType.COMMENT);
        Map<Long, UserDirectory.UserSummary> users = userDirectory.findByIds(
                all.stream().map(CommunityComment::getUserId).distinct().toList());
        Map<Long, String> authorEmails = users.values().stream()
                .collect(Collectors.toMap(UserDirectory.UserSummary::id,
                        user -> user.email() != null ? user.email() : ""));

        return all.stream()
                .filter(c -> c.getParentId() == null)
                .map(c -> {
                    String authorEmail = authorEmails.getOrDefault(c.getUserId(), "");
                    boolean likedByMe = likedCommentIds.contains(c.getId());
                    List<CommunityCommentVo> replies = byParent.getOrDefault(c.getId(), List.of()).stream()
                            .map(r -> {
                                String replyEmail = authorEmails.getOrDefault(r.getUserId(), "");
                                boolean replyLiked = likedCommentIds.contains(r.getId());
                                return CommunityCommentVo.from(r, replyEmail, replyLiked, List.of());
                            })
                            .toList();
                    return CommunityCommentVo.from(c, authorEmail, likedByMe, replies);
                })
                .toList();
    }

    @Transactional
    public void deleteComment(Long commentId) {
        UserContext ctx = requireAuth();
        CommunityComment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new BizException(ResultCode.COMMON_NOT_FOUND, "comment not found"));
        if (!comment.getUserId().equals(ctx.userId())) {
            throw new BizException(ResultCode.PERMISSION_DENIED, "comment does not belong to user");
        }
        commentRepository.deleteById(commentId);
        // 减少帖子评论数
        postRepository.adjustCommentCount(comment.getPostId(), -1);
    }

    // ========== 点赞 ==========

    @Transactional
    public boolean togglePostLike(Long postId) {
        UserContext ctx = requireAuth();
        CommunityPost post = loadPost(postId);
        boolean exists = likeRepository.exists(ctx.userId(), postId, LikeTargetType.POST);
        if (exists) {
            likeRepository.delete(ctx.userId(), postId, LikeTargetType.POST);
            postRepository.adjustLikeCount(postId, -1);
            return false;
        } else {
            likeRepository.save(CommunityLike.create(ctx.userId(), postId, LikeTargetType.POST));
            postRepository.adjustLikeCount(postId, 1);
            return true;
        }
    }

    @Transactional
    public boolean toggleCommentLike(Long commentId) {
        UserContext ctx = requireAuth();
        CommunityComment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new BizException(ResultCode.COMMON_NOT_FOUND, "comment not found"));
        boolean exists = likeRepository.exists(ctx.userId(), commentId, LikeTargetType.COMMENT);
        if (exists) {
            likeRepository.delete(ctx.userId(), commentId, LikeTargetType.COMMENT);
            commentRepository.adjustLikeCount(commentId, -1);
            return false;
        } else {
            likeRepository.save(CommunityLike.create(ctx.userId(), commentId, LikeTargetType.COMMENT));
            commentRepository.adjustLikeCount(commentId, 1);
            return true;
        }
    }

    // ========== 收藏 ==========

    @Transactional
    public boolean toggleFavorite(Long postId) {
        UserContext ctx = requireAuth();
        CommunityPost post = loadPost(postId);
        boolean exists = favoriteRepository.exists(ctx.userId(), postId);
        if (exists) {
            favoriteRepository.delete(ctx.userId(), postId);
            postRepository.adjustFavoriteCount(postId, -1);
            return false;
        } else {
            favoriteRepository.save(CommunityFavorite.create(ctx.userId(), postId));
            postRepository.adjustFavoriteCount(postId, 1);
            return true;
        }
    }

    // ========== 私有方法 ==========

    private CommunityPostVo toPostVo(CommunityPost post, Long currentUserId) {
        String authorEmail = userEmail(post.getUserId()).orElse("");
        boolean likedByMe = currentUserId != null
                && likeRepository.exists(currentUserId, post.getId(), LikeTargetType.POST);
        boolean favoritedByMe = currentUserId != null
                && favoriteRepository.exists(currentUserId, post.getId());
        return CommunityPostVo.from(post, authorEmail, likedByMe, favoritedByMe);
    }

    private List<CommunityPostVo> toPostVos(List<CommunityPost> posts, Long currentUserId) {
        if (posts.isEmpty()) return List.of();
        List<Long> postIds = posts.stream().map(CommunityPost::getId).toList();
        Set<Long> liked = currentUserId == null ? Set.of()
                : likeRepository.findExistingTargets(currentUserId, postIds, LikeTargetType.POST);
        Set<Long> favorited = currentUserId == null ? Set.of()
                : favoriteRepository.findExistingPosts(currentUserId, postIds);
        Map<Long, String> authors = userDirectory.findByIds(
                        posts.stream().map(CommunityPost::getUserId).distinct().toList())
                .values().stream().collect(Collectors.toMap(UserDirectory.UserSummary::id,
                        user -> user.email() != null ? user.email() : ""));
        return posts.stream()
                .map(post -> CommunityPostVo.from(post,
                        authors.getOrDefault(post.getUserId(), ""),
                        liked.contains(post.getId()), favorited.contains(post.getId())))
                .toList();
    }

    private CommunityPost loadPost(Long id) {
        return postRepository.findById(id)
                .orElseThrow(() -> new BizException(ResultCode.COMMON_NOT_FOUND, "post not found"));
    }

    private CommunityPost loadOwnedPost(Long id, Long currentUserId) {
        CommunityPost post = loadPost(id);
        if (!post.getUserId().equals(currentUserId)) {
            throw new BizException(ResultCode.PERMISSION_DENIED, "post does not belong to user");
        }
        return post;
    }

    private Optional<String> userEmail(Long userId) {
        if (userId == null) return Optional.empty();
        return userDirectory.findById(userId).map(UserDirectory.UserSummary::email);
    }

    private Long currentUserIdOrNull() {
        UserContext ctx = UserContextHolder.get();
        return ctx != null ? ctx.userId() : null;
    }

    private UserContext requireAuth() {
        UserContext ctx = UserContextHolder.get();
        if (ctx == null) {
            throw new BizException(ResultCode.AUTH_TOKEN_INVALID, "authentication required");
        }
        return ctx;
    }
}
