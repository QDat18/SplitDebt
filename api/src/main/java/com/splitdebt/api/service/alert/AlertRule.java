package com.splitdebt.api.service.alert;

import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.enums.AlertType;

import java.util.List;

/**
 * Một luật cảnh báo. Mỗi luật là một Spring bean riêng trong package service.alert.rules,
 * được GroupAlertService tự tìm thấy. Thêm luật mới = thêm một class.
 *
 * Luật chỉ ĐỌC dữ liệu và trả về danh sách cảnh báo muốn gửi; việc chống lặp và gửi đi
 * do GroupAlertService đảm nhận. Luật không được sửa dữ liệu nghiệp vụ.
 */
public interface AlertRule {

    AlertType type();

    boolean enabledFor(GroupAlertSetting setting);

    List<AlertCandidate> evaluate(AlertContext ctx);
}
