// Trách nhiệm file: Giao diện Bảng tin & Bình chọn nhóm (Google Classroom Stream + Poll).

import 'package:flutter/material.dart';

import '../../../core/theme/app_colors.dart';
import '../../../core/theme/app_dimensions.dart';
import '../data/group_board_repository.dart';
import '../models/group_board_model.dart';

class GroupBoardTab extends StatefulWidget {
  final int groupId;
  final String groupName;
  final GroupBoardRepository? repository;
  final List<GroupBoardPost>? initialPosts;
  final VoidCallback? onBoardChanged;
  final void Function(String initialTitle)? onCreateExpenseFromPost;

  const GroupBoardTab({
    super.key,
    required this.groupId,
    required this.groupName,
    this.repository,
    this.initialPosts,
    this.onBoardChanged,
    this.onCreateExpenseFromPost,
  });

  @override
  State<GroupBoardTab> createState() => _GroupBoardTabState();
}

class _GroupBoardTabState extends State<GroupBoardTab> {
  late final GroupBoardRepository _repo;
  List<GroupBoardPost> _posts = [];
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _repo = widget.repository ?? GroupBoardRepository();
    if (widget.initialPosts != null) {
      _posts = widget.initialPosts!;
      _loading = false;
    } else {
      _loadPosts();
    }
  }

  Future<void> _loadPosts() async {
    try {
      final list = await _repo.listPosts(widget.groupId);
      if (!mounted) return;
      setState(() {
        _posts = list;
        _loading = false;
        _error = null;
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error = 'Không tải được bảng tin nhóm. Hãy thử lại.';
      });
    }
  }

  void _replacePost(GroupBoardPost updated) {
    setState(() {
      final idx = _posts.indexWhere((p) => p.id == updated.id);
      if (idx >= 0) {
        _posts[idx] = updated;
      } else {
        _posts.insert(0, updated);
      }
      _posts.sort((a, b) {
        if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
        final at = a.createdAt ?? DateTime.fromMillisecondsSinceEpoch(0);
        final bt = b.createdAt ?? DateTime.fromMillisecondsSinceEpoch(0);
        return bt.compareTo(at);
      });
    });
    widget.onBoardChanged?.call();
  }

  Future<void> _openComposer(GroupPostType initialType) async {
    final created = await showModalBottomSheet<GroupBoardPost>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (_) => _CreateBoardPostSheet(
        groupId: widget.groupId,
        repository: _repo,
        initialType: initialType,
      ),
    );
    if (created != null && mounted) {
      _replacePost(created);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            created.isPoll
                ? 'Đã tạo bình chọn & thông báo cả nhóm'
                : 'Đã đăng thông báo & gửi nhắc cả nhóm',
          ),
          backgroundColor: AppColors.success,
        ),
      );
    }
  }

  Future<void> _handleVote(GroupBoardPost post, GroupBoardOption option) async {
    if (post.closed) return;
    final currentSelected = post.options
        .where((o) => o.selectedByMe)
        .map((o) => o.id)
        .toList();

    List<int> nextIds;
    if (post.allowMultiple) {
      nextIds = List<int>.from(currentSelected);
      if (nextIds.contains(option.id)) {
        nextIds.remove(option.id);
      } else {
        nextIds.add(option.id);
      }
    } else {
      nextIds = currentSelected.contains(option.id) ? [] : [option.id];
    }

    try {
      final updated = await _repo.vote(
        groupId: widget.groupId,
        postId: post.id,
        optionIds: nextIds,
      );
      if (mounted) _replacePost(updated);
    } catch (e) {
      _showError(e);
    }
  }

  Future<void> _handleAddOption(GroupBoardPost post) async {
    final ctrl = TextEditingController();
    final text = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Thêm phương án bình chọn'),
        content: TextField(
          controller: ctrl,
          autofocus: true,
          textCapitalization: TextCapitalization.sentences,
          decoration: const InputDecoration(
            hintText: 'Nhập phương án mới...',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Huỷ'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, ctrl.text.trim()),
            child: const Text('Thêm'),
          ),
        ],
      ),
    );
    if (text == null || text.isEmpty) return;
    try {
      final updated = await _repo.addOption(
        groupId: widget.groupId,
        postId: post.id,
        text: text,
      );
      if (mounted) _replacePost(updated);
    } catch (e) {
      _showError(e);
    }
  }

  Future<void> _handleToggleAck(GroupBoardPost post) async {
    try {
      final updated = await _repo.toggleAck(
        groupId: widget.groupId,
        postId: post.id,
      );
      if (mounted) _replacePost(updated);
    } catch (e) {
      _showError(e);
    }
  }

  Future<void> _openComments(GroupBoardPost post) async {
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (_) => _BoardCommentsSheet(
        groupId: widget.groupId,
        post: post,
        repository: _repo,
        onUpdated: (updated) {
          if (mounted) _replacePost(updated);
        },
      ),
    );
  }

  Future<void> _handleManageAction(GroupBoardPost post, String action) async {
    try {
      if (action == 'pin') {
        final updated = await _repo.togglePin(
          groupId: widget.groupId,
          postId: post.id,
        );
        if (mounted) _replacePost(updated);
      } else if (action == 'close') {
        final updated = await _repo.toggleClose(
          groupId: widget.groupId,
          postId: post.id,
        );
        if (mounted) _replacePost(updated);
      } else if (action == 'delete') {
        await _repo.deletePost(groupId: widget.groupId, postId: post.id);
        if (!mounted) return;
        setState(() {
          _posts.removeWhere((p) => p.id == post.id);
        });
        widget.onBoardChanged?.call();
      }
    } catch (e) {
      _showError(e);
    }
  }

  void _showError(Object error) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(error.toString().replaceAll('Exception: ', '')),
        backgroundColor: AppColors.error,
      ),
    );
  }

  String _formatTime(DateTime? dt) {
    if (dt == null) return '';
    final diff = DateTime.now().difference(dt);
    if (diff.inMinutes < 1) return 'Vừa xong';
    if (diff.inHours < 1) return '${diff.inMinutes} phút trước';
    if (diff.inDays < 1) return '${diff.inHours} giờ trước';
    return '${dt.day.toString().padLeft(2, '0')}/${dt.month.toString().padLeft(2, '0')} '
        '${dt.hour.toString().padLeft(2, '0')}:${dt.minute.toString().padLeft(2, '0')}';
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _buildComposerCard(),
        const SizedBox(height: 12),
        if (_loading)
          const Padding(
            padding: EdgeInsets.all(36),
            child: Center(child: CircularProgressIndicator.adaptive()),
          )
        else if (_error != null)
          Container(
            padding: const EdgeInsets.all(20),
            decoration: BoxDecoration(
              color: AppColors.n0,
              borderRadius: BorderRadius.circular(14),
            ),
            child: Column(
              children: [
                Text(_error!, style: const TextStyle(color: AppColors.error)),
                const SizedBox(height: 8),
                TextButton.icon(
                  onPressed: _loadPosts,
                  icon: const Icon(Icons.refresh_rounded),
                  label: const Text('Thử lại'),
                ),
              ],
            ),
          )
        else if (_posts.isEmpty)
          Container(
            padding: const EdgeInsets.all(28),
            decoration: BoxDecoration(
              color: AppColors.n0,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: AppColors.n200),
            ),
            child: const Column(
              children: [
                Icon(Icons.campaign_outlined, size: 40, color: AppColors.p500),
                SizedBox(height: 10),
                Text(
                  'Bảng tin nhóm đang trống',
                  style: TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w700,
                    color: AppColors.n900,
                  ),
                ),
                SizedBox(height: 4),
                Text(
                  'Đăng thông báo hoặc tạo bình chọn để cả nhóm cùng góp ý và chốt kế hoạch.',
                  textAlign: TextAlign.center,
                  style: TextStyle(
                    fontSize: 13,
                    color: AppColors.n500,
                    height: 1.4,
                  ),
                ),
              ],
            ),
          )
        else
          for (final post in _posts) ...[
            _buildPostCard(post),
            const SizedBox(height: 12),
          ],
      ],
    );
  }

  Widget _buildComposerCard() {
    return Container(
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppColors.n200),
        boxShadow: AppDimensions.shadowSm,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                width: 34,
                height: 34,
                decoration: BoxDecoration(
                  color: AppColors.p50,
                  borderRadius: BorderRadius.circular(10),
                ),
                child: const Icon(
                  Icons.campaign_rounded,
                  size: 18,
                  color: AppColors.primary,
                ),
              ),
              const SizedBox(width: 10),
              const Expanded(
                child: Text(
                  'Thông báo hoặc lấy ý kiến cả nhóm...',
                  style: TextStyle(
                    fontSize: 13.5,
                    color: AppColors.n500,
                    fontWeight: FontWeight.w500,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Row(
            children: [
              Expanded(
                child: OutlinedButton.icon(
                  onPressed: () => _openComposer(GroupPostType.announcement),
                  icon: const Icon(Icons.edit_notifications_outlined, size: 17),
                  label: const Text('Đăng thông báo'),
                  style: OutlinedButton.styleFrom(
                    foregroundColor: AppColors.n800,
                    side: const BorderSide(color: AppColors.n200),
                    padding: const EdgeInsets.symmetric(vertical: 10),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(11),
                    ),
                  ),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: FilledButton.icon(
                  onPressed: () => _openComposer(GroupPostType.poll),
                  icon: const Icon(Icons.poll_outlined, size: 17),
                  label: const Text('Tạo bình chọn'),
                  style: FilledButton.styleFrom(
                    backgroundColor: AppColors.primary,
                    padding: const EdgeInsets.symmetric(vertical: 10),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(11),
                    ),
                  ),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildPostCard(GroupBoardPost post) {
    final accent = post.isPoll ? const Color(0xFF4F46E5) : AppColors.primary;
    final initial = post.authorName.trim().isNotEmpty
        ? post.authorName.trim()[0].toUpperCase()
        : '?';

    String? winningOptionText;
    if (post.isPoll && post.options.isNotEmpty) {
      final sorted = List<GroupBoardOption>.from(post.options)
        ..sort((a, b) => b.voteCount.compareTo(a.voteCount));
      if (sorted.first.voteCount > 0) {
        winningOptionText = '${post.title} (${sorted.first.text})';
      }
    }

    return Container(
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(
          color: post.pinned ? accent.withValues(alpha: 0.45) : AppColors.n200,
          width: post.pinned ? 1.3 : 1,
        ),
        boxShadow: AppDimensions.shadowSm,
      ),
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              CircleAvatar(
                radius: 17,
                backgroundColor: accent.withValues(alpha: 0.12),
                child: Text(
                  initial,
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w700,
                    color: accent,
                  ),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Flexible(
                          child: Text(
                            post.authorName,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 13.5,
                              fontWeight: FontWeight.w700,
                              color: AppColors.n900,
                            ),
                          ),
                        ),
                        const SizedBox(width: 6),
                        Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 7,
                            vertical: 2,
                          ),
                          decoration: BoxDecoration(
                            color: accent.withValues(alpha: 0.10),
                            borderRadius: BorderRadius.circular(6),
                          ),
                          child: Text(
                            post.isPoll ? 'Bình chọn' : 'Thông báo',
                            style: TextStyle(
                              fontSize: 10.5,
                              fontWeight: FontWeight.w700,
                              color: accent,
                            ),
                          ),
                        ),
                      ],
                    ),
                    Text(
                      _formatTime(post.createdAt),
                      style: const TextStyle(
                        fontSize: 11.5,
                        color: AppColors.n500,
                      ),
                    ),
                  ],
                ),
              ),
              if (post.pinned)
                Container(
                  margin: const EdgeInsets.only(right: 4),
                  padding:
                      const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
                  decoration: BoxDecoration(
                    color: const Color(0xFFFEF3C7),
                    borderRadius: BorderRadius.circular(6),
                  ),
                  child: const Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(Icons.push_pin_rounded,
                          size: 12, color: Color(0xFFD97706)),
                      SizedBox(width: 3),
                      Text(
                        'Ghim',
                        style: TextStyle(
                          fontSize: 10.5,
                          fontWeight: FontWeight.w700,
                          color: Color(0xFFD97706),
                        ),
                      ),
                    ],
                  ),
                ),
              if (post.canManage)
                PopupMenuButton<String>(
                  icon: const Icon(
                    Icons.more_horiz_rounded,
                    size: 20,
                    color: AppColors.n500,
                  ),
                  onSelected: (v) => _handleManageAction(post, v),
                  itemBuilder: (_) => [
                    PopupMenuItem(
                      value: 'pin',
                      child: Text(post.pinned ? 'Bỏ ghim' : 'Ghim lên đầu'),
                    ),
                    if (post.isPoll)
                      PopupMenuItem(
                        value: 'close',
                        child: Text(
                          post.closed ? 'Mở lại bình chọn' : 'Đóng bình chọn',
                        ),
                      ),
                    const PopupMenuItem(
                      value: 'delete',
                      child: Text(
                        'Xoá bài',
                        style: TextStyle(color: AppColors.error),
                      ),
                    ),
                  ],
                ),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            post.title,
            style: const TextStyle(
              fontSize: 15.5,
              fontWeight: FontWeight.w700,
              color: AppColors.n900,
              height: 1.35,
            ),
          ),
          if (post.content != null && post.content!.trim().isNotEmpty) ...[
            const SizedBox(height: 6),
            Text(
              post.content!,
              style: const TextStyle(
                fontSize: 13.5,
                color: AppColors.n700,
                height: 1.45,
              ),
            ),
          ],
          if (post.isPoll) ...[
            const SizedBox(height: 10),
            Wrap(
              spacing: 6,
              runSpacing: 4,
              children: [
                _pollTag(
                  post.closed ? 'Đã đóng' : 'Đang mở',
                  post.closed ? AppColors.n500 : AppColors.success,
                ),
                _pollTag(
                  post.allowMultiple ? 'Chọn nhiều' : 'Chọn 1',
                  AppColors.n600,
                ),
                if (post.anonymous) _pollTag('Ẩn danh', const Color(0xFF7C3AED)),
              ],
            ),
            const SizedBox(height: 10),
            for (final opt in post.options) ...[
              _buildPollOptionRow(post, opt, accent),
              const SizedBox(height: 8),
            ],
            if (post.allowAddOption && !post.closed)
              TextButton.icon(
                onPressed: () => _handleAddOption(post),
                style: TextButton.styleFrom(
                  padding:
                      const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                  tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                ),
                icon: const Icon(Icons.add_circle_outline_rounded, size: 16),
                label: const Text(
                  'Thêm phương án',
                  style: TextStyle(fontSize: 12.5, fontWeight: FontWeight.w600),
                ),
              ),
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Text(
                  '${post.totalVoters} thành viên đã bình chọn',
                  style: const TextStyle(fontSize: 12, color: AppColors.n500),
                ),
                if (widget.onCreateExpenseFromPost != null)
                  TextButton.icon(
                    onPressed: () => widget.onCreateExpenseFromPost!(
                      winningOptionText ?? post.title,
                    ),
                    style: TextButton.styleFrom(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 8,
                        vertical: 4,
                      ),
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    ),
                    icon: const Icon(Icons.receipt_long_rounded, size: 15),
                    label: const Text(
                      'Tạo khoản chi',
                      style: TextStyle(
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
              ],
            ),
          ],
          const Divider(height: 18, color: AppColors.n100),
          Row(
            children: [
              _footerActionPill(
                icon: post.ackedByMe
                    ? Icons.thumb_up_alt_rounded
                    : Icons.thumb_up_alt_outlined,
                label: 'Đã xem (${post.ackCount})',
                active: post.ackedByMe,
                onTap: () => _handleToggleAck(post),
              ),
              const SizedBox(width: 8),
              _footerActionPill(
                icon: Icons.chat_bubble_outline_rounded,
                label: '${post.comments.length} ý kiến',
                active: false,
                onTap: () => _openComments(post),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _pollTag(String text, Color color) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2.5),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.10),
        borderRadius: BorderRadius.circular(999),
      ),
      child: Text(
        text,
        style: TextStyle(
          fontSize: 11,
          fontWeight: FontWeight.w600,
          color: color,
        ),
      ),
    );
  }

  Widget _buildPollOptionRow(
    GroupBoardPost post,
    GroupBoardOption opt,
    Color accent,
  ) {
    final pct = opt.percentage.clamp(0.0, 100.0);
    return InkWell(
      borderRadius: BorderRadius.circular(11),
      onTap: post.closed ? null : () => _handleVote(post, opt),
      child: Container(
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(11),
          border: Border.all(
            color: opt.selectedByMe
                ? accent
                : AppColors.n200,
            width: opt.selectedByMe ? 1.4 : 1,
          ),
        ),
        clipBehavior: Clip.antiAlias,
        child: Stack(
          children: [
            Positioned.fill(
              child: FractionallySizedBox(
                alignment: Alignment.centerLeft,
                widthFactor: pct / 100.0,
                child: Container(
                  color: opt.selectedByMe
                      ? accent.withValues(alpha: 0.14)
                      : AppColors.n100,
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      Icon(
                        post.allowMultiple
                            ? (opt.selectedByMe
                                ? Icons.check_box_rounded
                                : Icons.check_box_outline_blank_rounded)
                            : (opt.selectedByMe
                                ? Icons.check_circle_rounded
                                : Icons.radio_button_unchecked_rounded),
                        size: 18,
                        color: opt.selectedByMe ? accent : AppColors.n400,
                      ),
                      const SizedBox(width: 9),
                      Expanded(
                        child: Text(
                          opt.text,
                          style: TextStyle(
                            fontSize: 13.5,
                            fontWeight: opt.selectedByMe
                                ? FontWeight.w700
                                : FontWeight.w500,
                            color: AppColors.n900,
                          ),
                        ),
                      ),
                      const SizedBox(width: 8),
                      Text(
                        '${pct.round()}% (${opt.voteCount})',
                        style: TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w700,
                          color: opt.selectedByMe ? accent : AppColors.n600,
                        ),
                      ),
                    ],
                  ),
                  if (!post.anonymous && opt.voters.isNotEmpty) ...[
                    const SizedBox(height: 3),
                    Padding(
                      padding: const EdgeInsets.only(left: 27),
                      child: Text(
                        opt.voters.join(', '),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 11,
                          color: AppColors.n500,
                        ),
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _footerActionPill({
    required IconData icon,
    required String label,
    required bool active,
    required VoidCallback onTap,
  }) {
    return InkWell(
      borderRadius: BorderRadius.circular(18),
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 6),
        decoration: BoxDecoration(
          color: active
              ? AppColors.primary.withValues(alpha: 0.10)
              : const Color(0xFFF3F4F6),
          borderRadius: BorderRadius.circular(18),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              icon,
              size: 15,
              color: active ? AppColors.primary : AppColors.n600,
            ),
            const SizedBox(width: 5),
            Text(
              label,
              style: TextStyle(
                fontSize: 12,
                fontWeight: FontWeight.w600,
                color: active ? AppColors.primary : AppColors.n700,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _CreateBoardPostSheet extends StatefulWidget {
  final int groupId;
  final GroupBoardRepository repository;
  final GroupPostType initialType;

  const _CreateBoardPostSheet({
    required this.groupId,
    required this.repository,
    required this.initialType,
  });

  @override
  State<_CreateBoardPostSheet> createState() => _CreateBoardPostSheetState();
}

class _CreateBoardPostSheetState extends State<_CreateBoardPostSheet> {
  late GroupPostType _type;
  final _titleCtrl = TextEditingController();
  final _contentCtrl = TextEditingController();
  final List<TextEditingController> _optionCtrls = [
    TextEditingController(),
    TextEditingController(),
  ];
  bool _pinned = false;
  bool _allowMultiple = false;
  bool _anonymous = false;
  bool _allowAddOption = true;
  bool _submitting = false;

  @override
  void initState() {
    super.initState();
    _type = widget.initialType;
  }

  @override
  void dispose() {
    _titleCtrl.dispose();
    _contentCtrl.dispose();
    for (final c in _optionCtrls) {
      c.dispose();
    }
    super.dispose();
  }

  Future<void> _submit() async {
    final title = _titleCtrl.text.trim();
    if (title.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Vui lòng nhập tiêu đề hoặc câu hỏi')),
      );
      return;
    }
    final opts = _optionCtrls
        .map((c) => c.text.trim())
        .where((s) => s.isNotEmpty)
        .toList();
    if (_type == GroupPostType.poll && opts.length < 2) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Bình chọn cần ít nhất 2 phương án')),
      );
      return;
    }

    setState(() => _submitting = true);
    try {
      final created = await widget.repository.createPost(
        groupId: widget.groupId,
        type: _type,
        title: title,
        content: _contentCtrl.text.trim().isEmpty
            ? null
            : _contentCtrl.text.trim(),
        pinned: _pinned,
        allowMultiple: _allowMultiple,
        anonymous: _anonymous,
        allowAddOption: _allowAddOption,
        options: opts,
      );
      if (mounted) Navigator.pop(context, created);
    } catch (e) {
      if (!mounted) return;
      setState(() => _submitting = false);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(e.toString().replaceAll('Exception: ', '')),
          backgroundColor: AppColors.error,
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final bottom = MediaQuery.of(context).viewInsets.bottom;
    return Container(
      decoration: const BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.vertical(top: Radius.circular(22)),
      ),
      padding: EdgeInsets.fromLTRB(18, 14, 18, 18 + bottom),
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Center(
              child: Container(
                width: 38,
                height: 4,
                decoration: BoxDecoration(
                  color: AppColors.n200,
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                ChoiceChip(
                  label: const Text('📢 Thông báo'),
                  selected: _type == GroupPostType.announcement,
                  onSelected: (_) =>
                      setState(() => _type = GroupPostType.announcement),
                ),
                const SizedBox(width: 8),
                ChoiceChip(
                  label: const Text('📊 Bình chọn'),
                  selected: _type == GroupPostType.poll,
                  onSelected: (_) => setState(() => _type = GroupPostType.poll),
                ),
              ],
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _titleCtrl,
              textCapitalization: TextCapitalization.sentences,
              decoration: InputDecoration(
                labelText: _type == GroupPostType.poll
                    ? 'Câu hỏi bình chọn *'
                    : 'Tiêu đề thông báo *',
                hintText: _type == GroupPostType.poll
                    ? 'Ví dụ: Cuối tuần ăn lẩu hay nướng?'
                    : 'Ví dụ: Chốt lịch họp nhóm tối thứ 6',
                border: const OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _contentCtrl,
              minLines: 2,
              maxLines: 4,
              textCapitalization: TextCapitalization.sentences,
              decoration: const InputDecoration(
                labelText: 'Mô tả thêm (tuỳ chọn)',
                hintText: 'Ghi chú thời gian, địa điểm hoặc hướng dẫn...',
                border: OutlineInputBorder(),
              ),
            ),
            if (_type == GroupPostType.poll) ...[
              const SizedBox(height: 12),
              const Text(
                'Các phương án trả lời',
                style: TextStyle(fontSize: 13, fontWeight: FontWeight.w700),
              ),
              const SizedBox(height: 6),
              for (int i = 0; i < _optionCtrls.length; i++) ...[
                Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _optionCtrls[i],
                        textCapitalization: TextCapitalization.sentences,
                        decoration: InputDecoration(
                          isDense: true,
                          hintText: 'Phương án ${i + 1}',
                          border: const OutlineInputBorder(),
                        ),
                      ),
                    ),
                    if (_optionCtrls.length > 2)
                      IconButton(
                        icon: const Icon(Icons.close_rounded, size: 18),
                        onPressed: () {
                          setState(() {
                            _optionCtrls.removeAt(i).dispose();
                          });
                        },
                      ),
                  ],
                ),
                const SizedBox(height: 8),
              ],
              if (_optionCtrls.length < 10)
                Align(
                  alignment: Alignment.centerLeft,
                  child: TextButton.icon(
                    onPressed: () {
                      setState(() => _optionCtrls.add(TextEditingController()));
                    },
                    icon: const Icon(Icons.add_rounded, size: 18),
                    label: const Text('Thêm phương án'),
                  ),
                ),
              SwitchListTile.adaptive(
                dense: true,
                contentPadding: EdgeInsets.zero,
                title: const Text('Cho phép chọn nhiều phương án'),
                value: _allowMultiple,
                onChanged: (v) => setState(() => _allowMultiple = v),
              ),
              SwitchListTile.adaptive(
                dense: true,
                contentPadding: EdgeInsets.zero,
                title: const Text('Bình chọn ẩn danh'),
                value: _anonymous,
                onChanged: (v) => setState(() => _anonymous = v),
              ),
              SwitchListTile.adaptive(
                dense: true,
                contentPadding: EdgeInsets.zero,
                title: const Text('Cho thành viên thêm phương án'),
                value: _allowAddOption,
                onChanged: (v) => setState(() => _allowAddOption = v),
              ),
            ],
            SwitchListTile.adaptive(
              dense: true,
              contentPadding: EdgeInsets.zero,
              title: const Text('Ghim lên đầu Bảng tin'),
              value: _pinned,
              onChanged: (v) => setState(() => _pinned = v),
            ),
            const SizedBox(height: 8),
            FilledButton(
              onPressed: _submitting ? null : _submit,
              style: FilledButton.styleFrom(
                backgroundColor: AppColors.primary,
                padding: const EdgeInsets.symmetric(vertical: 14),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
              child: _submitting
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(
                        strokeWidth: 2,
                        color: Colors.white,
                      ),
                    )
                  : Text(
                      _type == GroupPostType.poll
                          ? 'Tạo bình chọn & Gửi thông báo'
                          : 'Đăng thông báo & Gửi nhắc nhóm',
                      style: const TextStyle(fontWeight: FontWeight.w700),
                    ),
            ),
          ],
        ),
      ),
    );
  }
}

class _BoardCommentsSheet extends StatefulWidget {
  final int groupId;
  final GroupBoardPost post;
  final GroupBoardRepository repository;
  final void Function(GroupBoardPost updated) onUpdated;

  const _BoardCommentsSheet({
    required this.groupId,
    required this.post,
    required this.repository,
    required this.onUpdated,
  });

  @override
  State<_BoardCommentsSheet> createState() => _BoardCommentsSheetState();
}

class _BoardCommentsSheetState extends State<_BoardCommentsSheet> {
  late GroupBoardPost _post;
  final _ctrl = TextEditingController();
  bool _sending = false;

  @override
  void initState() {
    super.initState();
    _post = widget.post;
  }

  @override
  void dispose() {
    _ctrl.dispose();
    super.dispose();
  }

  Future<void> _send() async {
    final text = _ctrl.text.trim();
    if (text.isEmpty) return;
    setState(() => _sending = true);
    try {
      final updated = await widget.repository.addComment(
        groupId: widget.groupId,
        postId: _post.id,
        content: text,
      );
      if (!mounted) return;
      _ctrl.clear();
      setState(() {
        _post = updated;
        _sending = false;
      });
      widget.onUpdated(updated);
    } catch (e) {
      if (!mounted) return;
      setState(() => _sending = false);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(e.toString().replaceAll('Exception: ', '')),
          backgroundColor: AppColors.error,
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final bottom = MediaQuery.of(context).viewInsets.bottom;
    return Container(
      height: MediaQuery.of(context).size.height * 0.65,
      decoration: const BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.vertical(top: Radius.circular(22)),
      ),
      padding: EdgeInsets.only(bottom: bottom),
      child: Column(
        children: [
          const SizedBox(height: 10),
          Container(
            width: 38,
            height: 4,
            decoration: BoxDecoration(
              color: AppColors.n200,
              borderRadius: BorderRadius.circular(2),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 10),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    'Ý kiến · ${_post.title}',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontSize: 15,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
                IconButton(
                  icon: const Icon(Icons.close_rounded),
                  onPressed: () => Navigator.pop(context),
                ),
              ],
            ),
          ),
          const Divider(height: 1, color: AppColors.n100),
          Expanded(
            child: _post.comments.isEmpty
                ? const Center(
                    child: Text(
                      'Chưa có ý kiến nào.\nHãy là người đầu tiên nêu ý kiến!',
                      textAlign: TextAlign.center,
                      style: TextStyle(color: AppColors.n500, fontSize: 13.5),
                    ),
                  )
                : ListView.separated(
                    padding: const EdgeInsets.all(16),
                    itemCount: _post.comments.length,
                    separatorBuilder: (_, __) => const SizedBox(height: 10),
                    itemBuilder: (_, idx) {
                      final c = _post.comments[idx];
                      return Container(
                        padding: const EdgeInsets.all(12),
                        decoration: BoxDecoration(
                          color: const Color(0xFFF8FAFC),
                          borderRadius: BorderRadius.circular(12),
                          border: Border.all(color: AppColors.n100),
                        ),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              c.authorName,
                              style: const TextStyle(
                                fontSize: 12.5,
                                fontWeight: FontWeight.w700,
                                color: AppColors.n800,
                              ),
                            ),
                            const SizedBox(height: 3),
                            Text(
                              c.content,
                              style: const TextStyle(
                                fontSize: 13.5,
                                color: AppColors.n900,
                              ),
                            ),
                          ],
                        ),
                      );
                    },
                  ),
          ),
          Container(
            padding: const EdgeInsets.fromLTRB(12, 8, 12, 12),
            decoration: const BoxDecoration(
              border: Border(top: BorderSide(color: AppColors.n100)),
            ),
            child: Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _ctrl,
                    textCapitalization: TextCapitalization.sentences,
                    decoration: InputDecoration(
                      isDense: true,
                      hintText: 'Viết ý kiến của bạn...',
                      filled: true,
                      fillColor: const Color(0xFFF3F4F6),
                      border: OutlineInputBorder(
                        borderRadius: BorderRadius.circular(20),
                        borderSide: BorderSide.none,
                      ),
                      contentPadding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 10,
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                IconButton.filled(
                  onPressed: _sending ? null : _send,
                  icon: const Icon(Icons.send_rounded, size: 18),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

