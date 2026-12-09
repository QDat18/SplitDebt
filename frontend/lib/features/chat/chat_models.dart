enum ChatStatus { sent, pending, failed, rejected }

/// Trạng thái hành động gắn với thẻ bot (backend: BotActionDto).
class BotAction {
  final int id;
  final String actionType;

  /// PENDING, CONFIRMED, CANCELLED, EXPIRED, FAILED, UNDONE
  final String status;
  final int? requesterId;
  final DateTime? expiresAt;
  final DateTime? undoableUntil;
  final String? errorMessage;

  const BotAction({
    required this.id,
    required this.actionType,
    required this.status,
    this.requesterId,
    this.expiresAt,
    this.undoableUntil,
    this.errorMessage,
  });

  static DateTime? _date(Object? v) =>
      v is String ? DateTime.tryParse(v)?.toLocal() : null;

  factory BotAction.fromJson(Map<String, dynamic> json) => BotAction(
        id: (json['id'] as num).toInt(),
        actionType: json['actionType'] as String? ?? '',
        status: json['status'] as String? ?? 'PENDING',
        requesterId: (json['requesterId'] as num?)?.toInt(),
        expiresAt: _date(json['expiresAt']),
        undoableUntil: _date(json['undoableUntil']),
        errorMessage: json['errorMessage'] as String?,
      );

  bool isPendingFor(int userId, DateTime now) =>
      status == 'PENDING' &&
      requesterId == userId &&
      (expiresAt == null || now.isBefore(expiresAt!));

  bool canUndoFor(int userId, DateTime now) =>
      status == 'CONFIRMED' &&
      requesterId == userId &&
      undoableUntil != null &&
      now.isBefore(undoableUntil!);

  /// Trạng thái hiển thị, tính cả trường hợp đã quá hạn ở phía máy.
  String effectiveStatus(DateTime now) {
    if (status == 'PENDING' && expiresAt != null && now.isAfter(expiresAt!)) {
      return 'EXPIRED';
    }
    return status;
  }
}

/// Lựa chọn nhanh trên thẻ bot (vd chọn đúng người khi tag tên bị trùng).
class BotCardOption {
  final String label;
  final String command;

  const BotCardOption({required this.label, required this.command});
}

/// Nội dung có cấu trúc của thẻ bot (backend: BotCard, lưu ở payload).
class BotCardData {
  /// INFO, CONFIRM, RESULT, ERROR, HELP, CHOICE
  final String kind;
  final String title;
  final List<String> lines;
  final int? actionId;
  final List<BotCardOption> options;
  final bool viaAi;

  const BotCardData({
    required this.kind,
    required this.title,
    this.lines = const [],
    this.actionId,
    this.options = const [],
    this.viaAi = false,
  });

  static BotCardData? tryParse(Object? payload) {
    if (payload is! Map) return null;
    final kind = payload['kind'];
    final title = payload['title'];
    if (kind is! String || title is! String) return null;
    final rawLines = payload['lines'];
    final rawOptions = payload['options'];
    return BotCardData(
      kind: kind,
      title: title,
      lines: rawLines is List ? rawLines.map((e) => '$e').toList() : const [],
      actionId: (payload['actionId'] as num?)?.toInt(),
      options: rawOptions is List
          ? rawOptions
              .whereType<Map>()
              .map((o) => BotCardOption(
                    label: '${o['label'] ?? ''}',
                    command: '${o['command'] ?? ''}',
                  ))
              .where((o) => o.command.isNotEmpty)
              .toList()
          : const [],
      viaAi: payload['viaAi'] == true,
    );
  }
}

class ChatMessage {
  final int? id;
  final int groupId;
  final int senderId;
  final String senderName;
  final String content;
  final DateTime createdAt;
  final String clientMessageId;
  final ChatStatus status;
  final String? errorMessage;

  /// TEXT hoặc BOT_CARD.
  final String type;

  /// Nội dung thẻ bot (null với tin nhắn chữ hoặc tin bot kiểu cũ).
  final BotCardData? botCard;

  /// Trạng thái nút bấm của thẻ (null nếu thẻ không có hành động).
  final BotAction? botAction;

  const ChatMessage({
    this.id,
    required this.groupId,
    required this.senderId,
    required this.senderName,
    required this.content,
    required this.createdAt,
    required this.clientMessageId,
    this.status = ChatStatus.sent,
    this.errorMessage,
    this.type = 'TEXT',
    this.botCard,
    this.botAction,
  });

  factory ChatMessage.fromJson(Map<String, dynamic> json,
      {ChatStatus status = ChatStatus.sent}) {
    return ChatMessage(
      id: json['id'] as int?,
      groupId: json['groupId'] as int,
      senderId: json['senderId'] as int,
      senderName: json['senderName'] as String? ?? '',
      content: json['content'] as String? ?? '',
      createdAt: json['createdAt'] != null
          ? DateTime.parse(json['createdAt'] as String).toLocal()
          : DateTime.now(),
      clientMessageId: json['clientMessageId'] as String? ?? '',
      status: status,
      type: json['type'] as String? ?? 'TEXT',
      botCard: BotCardData.tryParse(json['payload']),
      botAction: json['action'] is Map<String, dynamic>
          ? BotAction.fromJson(json['action'] as Map<String, dynamic>)
          : null,
    );
  }

  ChatMessage copyWith({
    int? id,
    int? groupId,
    int? senderId,
    String? senderName,
    String? content,
    DateTime? createdAt,
    String? clientMessageId,
    ChatStatus? status,
    String? errorMessage,
    BotAction? botAction,
  }) {
    return ChatMessage(
      id: id ?? this.id,
      groupId: groupId ?? this.groupId,
      senderId: senderId ?? this.senderId,
      senderName: senderName ?? this.senderName,
      content: content ?? this.content,
      createdAt: createdAt ?? this.createdAt,
      clientMessageId: clientMessageId ?? this.clientMessageId,
      status: status ?? this.status,
      errorMessage: errorMessage ?? this.errorMessage,
      type: type,
      botCard: botCard,
      botAction: botAction ?? this.botAction,
    );
  }

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is ChatMessage &&
          runtimeType == other.runtimeType &&
          id == other.id &&
          clientMessageId == other.clientMessageId &&
          status == other.status &&
          botAction?.status == other.botAction?.status;

  @override
  int get hashCode =>
      Object.hash(id, clientMessageId, status, botAction?.status);
}

class MessagePage {
  final List<ChatMessage> messages;
  final bool hasMore;

  const MessagePage({
    required this.messages,
    required this.hasMore,
  });
}

