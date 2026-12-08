import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/groups/data/group_board_repository.dart';
import 'package:split_debt/features/groups/models/group_board_model.dart';
import 'package:split_debt/features/groups/widgets/group_board_tab.dart';

class _FakeBoardRepo extends GroupBoardRepository {
  GroupBoardPost? lastVotedPost;
  int ackCalls = 0;

  @override
  Future<GroupBoardPost> vote({
    required int groupId,
    required int postId,
    required List<int> optionIds,
  }) async {
    return lastVotedPost!;
  }

  @override
  Future<GroupBoardPost> toggleAck({
    required int groupId,
    required int postId,
  }) async {
    ackCalls++;
    return GroupBoardPost.fromJson({
      'id': postId,
      'groupId': groupId,
      'authorName': 'An',
      'type': 'ANNOUNCEMENT',
      'title': 'Chốt lịch đi chơi',
      'content': 'Tập trung lúc 7h sáng',
      'pinned': true,
      'ackCount': 2,
      'ackedByMe': true,
      'options': [],
      'comments': [],
    });
  }
}

void main() {
  test('GroupBoardPost.fromJson parses poll options and comments', () {
    final post = GroupBoardPost.fromJson({
      'id': 10,
      'groupId': 3,
      'authorId': 1,
      'authorName': 'Minh',
      'type': 'POLL',
      'title': 'Cuối tuần ăn gì?',
      'pinned': false,
      'allowMultiple': true,
      'anonymous': false,
      'allowAddOption': true,
      'closed': false,
      'canManage': true,
      'totalVoters': 2,
      'ackCount': 1,
      'ackedByMe': false,
      'options': [
        {
          'id': 101,
          'text': 'Lẩu Thái',
          'sortOrder': 0,
          'voteCount': 2,
          'percentage': 100.0,
          'selectedByMe': true,
          'voters': ['Minh', 'Lan'],
        },
      ],
      'comments': [
        {
          'id': 501,
          'authorId': 2,
          'authorName': 'Lan',
          'content': 'Chốt lẩu nhé!',
        },
      ],
    });

    expect(post.isPoll, isTrue);
    expect(post.options, hasLength(1));
    expect(post.options.first.voters, ['Minh', 'Lan']);
    expect(post.comments.single.content, 'Chốt lẩu nhé!');
  });

  testWidgets(
      'GroupBoardTab renders announcement and poll, supports vote, ack, and create expense',
      (tester) async {
    final fakeRepo = _FakeBoardRepo();
    String? createdExpenseTitle;

    final announcement = GroupBoardPost.fromJson({
      'id': 1,
      'groupId': 5,
      'authorName': 'An',
      'type': 'ANNOUNCEMENT',
      'title': 'Chốt lịch đi chơi',
      'content': 'Tập trung lúc 7h sáng',
      'pinned': true,
      'ackCount': 1,
      'ackedByMe': false,
      'options': [],
      'comments': [],
    });

    final poll = GroupBoardPost.fromJson({
      'id': 2,
      'groupId': 5,
      'authorName': 'Bình',
      'type': 'POLL',
      'title': 'Ăn tối ở đâu?',
      'pinned': false,
      'allowMultiple': false,
      'anonymous': false,
      'allowAddOption': false,
      'closed': false,
      'totalVoters': 1,
      'ackCount': 0,
      'ackedByMe': false,
      'options': [
        {
          'id': 11,
          'text': 'Lẩu bò',
          'sortOrder': 0,
          'voteCount': 1,
          'percentage': 100.0,
          'selectedByMe': false,
          'voters': ['Bình'],
        },
        {
          'id': 12,
          'text': 'Nướng BBQ',
          'sortOrder': 1,
          'voteCount': 0,
          'percentage': 0.0,
          'selectedByMe': false,
          'voters': [],
        },
      ],
      'comments': [],
    });

    fakeRepo.lastVotedPost = GroupBoardPost.fromJson({
      'id': 2,
      'groupId': 5,
      'authorName': 'Bình',
      'type': 'POLL',
      'title': 'Ăn tối ở đâu?',
      'pinned': false,
      'allowMultiple': false,
      'anonymous': false,
      'allowAddOption': false,
      'closed': false,
      'totalVoters': 2,
      'ackCount': 0,
      'ackedByMe': false,
      'options': [
        {
          'id': 11,
          'text': 'Lẩu bò',
          'sortOrder': 0,
          'voteCount': 1,
          'percentage': 50.0,
          'selectedByMe': false,
          'voters': ['Bình'],
        },
        {
          'id': 12,
          'text': 'Nướng BBQ',
          'sortOrder': 1,
          'voteCount': 1,
          'percentage': 50.0,
          'selectedByMe': true,
          'voters': ['Bình', 'Tôi'],
        },
      ],
      'comments': [],
    });

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SingleChildScrollView(
            padding: const EdgeInsets.all(16),
            child: GroupBoardTab(
              groupId: 5,
              groupName: 'Nhóm test',
              repository: fakeRepo,
              initialPosts: [announcement, poll],
              onCreateExpenseFromPost: (title) => createdExpenseTitle = title,
            ),
          ),
        ),
      ),
    );

    expect(find.text('Chốt lịch đi chơi'), findsOneWidget);
    expect(find.text('Ăn tối ở đâu?'), findsOneWidget);
    expect(find.text('Đã xem (1)'), findsOneWidget);

    await tester.tap(find.text('Đã xem (1)'));
    await tester.pumpAndSettle();
    expect(fakeRepo.ackCalls, 1);
    expect(find.text('Đã xem (2)'), findsOneWidget);

    await tester.tap(find.text('Nướng BBQ'));
    await tester.pumpAndSettle();
    expect(find.text('50% (1)'), findsNWidgets(2));

    await tester.ensureVisible(find.text('Tạo khoản chi'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Tạo khoản chi'));
    await tester.pump();
    expect(createdExpenseTitle, contains('Ăn tối ở đâu?'));
  });
}

