package com.campus.trading.api.dto.comment;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateCommentRequest(
        @Positive(message = "父留言编号无效")
        Long parentId,

        @NotBlank(message = "留言内容不能为空")
        @Size(max = 500, message = "留言内容不能超过 500 字")
        String content
) {
}
