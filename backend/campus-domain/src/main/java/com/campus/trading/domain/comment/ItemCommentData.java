package com.campus.trading.domain.comment;

import java.time.LocalDateTime;
import java.util.List;

public record ItemCommentData(
        Long id,
        Long itemId,
        Long userId,
        String userNickname,
        boolean isSeller,
        Long parentId,
        Long replyToUserId,
        String replyToNickname,
        String content,
        LocalDateTime createdAt,
        List<ItemCommentData> replies
) {
}
