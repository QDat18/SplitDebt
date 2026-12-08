import '../../../core/network/dio_client.dart';
import '../models/group_board_model.dart';

class GroupBoardRepository {
  Future<List<GroupBoardPost>> listPosts(int groupId) async {
    final res = await dioClient.get('/v1/groups/$groupId/board');
    final data = res.data['data'] as List? ?? const [];
    return data
        .map((e) => GroupBoardPost.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }

  Future<GroupBoardPost> createPost({
    required int groupId,
    required GroupPostType type,
    required String title,
    String? content,
    bool pinned = false,
    bool allowMultiple = false,
    bool anonymous = false,
    bool allowAddOption = false,
    DateTime? expiresAt,
    List<String> options = const [],
  }) async {
    final res = await dioClient.post(
      '/v1/groups/$groupId/board',
      data: {
        'type': type == GroupPostType.poll ? 'POLL' : 'ANNOUNCEMENT',
        'title': title,
        'content': content,
        'pinned': pinned,
        'allowMultiple': allowMultiple,
        'anonymous': anonymous,
        'allowAddOption': allowAddOption,
        if (expiresAt != null) 'expiresAt': expiresAt.toIso8601String(),
        'options': options,
      },
    );
    return GroupBoardPost.fromJson(Map<String, dynamic>.from(res.data['data']));
  }

  Future<GroupBoardPost> vote({
    required int groupId,
    required int postId,
    required List<int> optionIds,
  }) async {
    final res = await dioClient.post(
      '/v1/groups/$groupId/board/$postId/vote',
      data: {'optionIds': optionIds},
    );
    return GroupBoardPost.fromJson(Map<String, dynamic>.from(res.data['data']));
  }

  Future<GroupBoardPost> addOption({
    required int groupId,
    required int postId,
    required String text,
  }) async {
    final res = await dioClient.post(
      '/v1/groups/$groupId/board/$postId/options',
      data: {'text': text},
    );
    return GroupBoardPost.fromJson(Map<String, dynamic>.from(res.data['data']));
  }

  Future<GroupBoardPost> toggleAck({
    required int groupId,
    required int postId,
  }) async {
    final res = await dioClient.post('/v1/groups/$groupId/board/$postId/ack');
    return GroupBoardPost.fromJson(Map<String, dynamic>.from(res.data['data']));
  }

  Future<GroupBoardPost> addComment({
    required int groupId,
    required int postId,
    required String content,
  }) async {
    final res = await dioClient.post(
      '/v1/groups/$groupId/board/$postId/comments',
      data: {'content': content},
    );
    return GroupBoardPost.fromJson(Map<String, dynamic>.from(res.data['data']));
  }

  Future<GroupBoardPost> togglePin({
    required int groupId,
    required int postId,
  }) async {
    final res = await dioClient.patch('/v1/groups/$groupId/board/$postId/pin');
    return GroupBoardPost.fromJson(Map<String, dynamic>.from(res.data['data']));
  }

  Future<GroupBoardPost> toggleClose({
    required int groupId,
    required int postId,
  }) async {
    final res =
        await dioClient.patch('/v1/groups/$groupId/board/$postId/close');
    return GroupBoardPost.fromJson(Map<String, dynamic>.from(res.data['data']));
  }

  Future<void> deletePost({
    required int groupId,
    required int postId,
  }) async {
    await dioClient.delete('/v1/groups/$groupId/board/$postId');
  }
}

