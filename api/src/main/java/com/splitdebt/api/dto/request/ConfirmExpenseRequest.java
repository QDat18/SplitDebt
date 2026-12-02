/**
 * Trách nhiệm file: Nhận payload xác nhận đồng ý hoặc từ chối kèm bình luận trên khoản chi.
 */

package com.splitdebt.api.dto.request;

import com.splitdebt.api.entity.enums.ApprovalStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConfirmExpenseRequest {
    private ApprovalStatus status;
    private String comment;
}

