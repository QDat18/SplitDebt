/**
 * Trách nhiệm file: Định nghĩa payload yêu cầu cập nhật thông tin cá nhân của người dùng.
 */

package com.splitdebt.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateProfileRequest {

    @NotBlank(message = "Họ và tên không được để trống")
    @Size(max = 100, message = "Họ và tên tối đa 100 ký tự")
    private String fullName;

    @Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
    private String phone;

    @Size(max = 20, message = "Mã BIN ngân hàng tối đa 20 ký tự")
    private String bankBin;

    @Size(max = 50, message = "Số tài khoản tối đa 50 ký tự")
    private String bankAccountNumber;

    @Size(max = 100, message = "Tên chủ tài khoản tối đa 100 ký tự")
    private String bankAccountName;

    @Size(max = 20, message = "Số MoMo tối đa 20 ký tự")
    private String momoPhone;
}

