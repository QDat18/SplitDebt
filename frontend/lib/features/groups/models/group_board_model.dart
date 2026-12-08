DateTime? _parseServerDate(dynamic rawValue) {
  final raw = rawValue?.toString().trim() ?? '';
  if (raw.isEmpty) return null;
  final hasZone =
      raw.endsWith('Z') || RegExp(r'[+-]\d{2}:?\d{2}$').hasMatch(raw);
  return DateTime.tryParse(hasZone ? raw : '${raw}Z')?.toLocal();
}

enum GroupPostType { announcement, poll }

class GroupBoardOption {
  final int id;
  final String text;
  final int sortOrder;
  final int voteCount;
  final double percentage;
  final bool selectedByMe;
  final List<String> voters;

  const GroupBoardOption({
    required this.id,
    required this.text,
    required this.sortOrder,
    required this.voteCount,
    required this.percentage,
    required this.selectedByMe,
    required this.voters,
  });

  factory GroupBoardOption.fromJson(Map<String, dynamic> json) {
    return GroupBoardOption(
      id: (json['id'] as num?)?.toInt() ?? 0,
      text: json['text']?.toString() ?? '',
      sortOrder: (json['sortOrder'] as num?)?.toInt() ?? 0,
      voteCount: (json['voteCount'] as num?)?.toInt() ?? 0,
      percentage: (json['percentage'] as num?)?.toDouble() ?? 0.0,
      selectedByMe: json['selectedByMe'] == true,
      voters: (json['voters'] as List? ?? const [])
          .map((e) => e.toString())
          .toList(),
    );
  }
}

class GroupBoardComment {
  final int id;
  final int? authorId;
  final String authorName;
  final String content;
  final DateTime? createdAt;

  const GroupBoardComment({
    required this.id,
    this.authorId,
    required this.authorName,
    required this.content,
    this.createdAt,
  });

  factory GroupBoardComment.fromJson(Map<String, dynamic> json) {
    return GroupBoardComment(
      id: (json['id'] as num?)?.toInt() ?? 0,
      authorId: (json['authorId'] as num?)?.toInt(),
      authorName: json['authorName']?.toString() ?? 'Thành viên',
      content: json['content']?.toString() ?? '',
      createdAt: _parseServerDate(json['createdAt']),
    );
  }
}

class GroupBoardPost {
  final int id;
  final int groupId;
  final int? authorId;
  final String authorName;
  final GroupPostType type;
  final String title;
  final String? content;
  final bool pinned;
  final bool allowMultiple;
  final bool anonymous;
  final bool allowAddOption;
  final bool closed;
  final DateTime? expiresAt;
  final DateTime? createdAt;
  final bool canManage;
  final int totalVoters;
  final List<GroupBoardOption> options;
  final int ackCount;
  final bool ackedByMe;
  final List<GroupBoardComment> comments;

  const GroupBoardPost({
    required this.id,
    required this.groupId,
    this.authorId,
    required this.authorName,
    required this.type,
    required this.title,
    this.content,
    required this.pinned,
    required this.allowMultiple,
    required this.anonymous,
    required this.allowAddOption,
    required this.closed,
    this.expiresAt,
    this.createdAt,
    required this.canManage,
    required this.totalVoters,
    required this.options,
    required this.ackCount,
    required this.ackedByMe,
    required this.comments,
  });

  bool get isPoll => type == GroupPostType.poll;

  factory GroupBoardPost.fromJson(Map<String, dynamic> json) {
    final typeRaw = json['type']?.toString().toUpperCase() ?? 'ANNOUNCEMENT';
    return GroupBoardPost(
      id: (json['id'] as num?)?.toInt() ?? 0,
      groupId: (json['groupId'] as num?)?.toInt() ?? 0,
      authorId: (json['authorId'] as num?)?.toInt(),
      authorName: json['authorName']?.toString() ?? 'Thành viên',
      type: typeRaw == 'POLL' ? GroupPostType.poll : GroupPostType.announcement,
      title: json['title']?.toString() ?? '',
      content: json['content']?.toString(),
      pinned: json['pinned'] == true,
      allowMultiple: json['allowMultiple'] == true,
      anonymous: json['anonymous'] == true,
      allowAddOption: json['allowAddOption'] == true,
      closed: json['closed'] == true,
      expiresAt: _parseServerDate(json['expiresAt']),
      createdAt: _parseServerDate(json['createdAt']),
      canManage: json['canManage'] == true,
      totalVoters: (json['totalVoters'] as num?)?.toInt() ?? 0,
      options: (json['options'] as List? ?? const [])
          .map((e) => GroupBoardOption.fromJson(Map<String, dynamic>.from(e)))
          .toList(),
      ackCount: (json['ackCount'] as num?)?.toInt() ?? 0,
      ackedByMe: json['ackedByMe'] == true,
      comments: (json['comments'] as List? ?? const [])
          .map((e) => GroupBoardComment.fromJson(Map<String, dynamic>.from(e)))
          .toList(),
    );
  }
}

