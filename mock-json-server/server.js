// JSON Server + Custom REST Middleware cho demo SplitDebt sử dụng CSDL db.json.
const path = require('path');
const jsonServer = require('json-server');

const server = jsonServer.create();
const router = jsonServer.router(path.join(__dirname, 'db.json'));
const middlewares = jsonServer.defaults({ logger: true });

server.use(middlewares);
server.use(jsonServer.bodyParser);

// CORS cho Flutter Web / Mobile
server.use((req, res, next) => {
  res.header('Access-Control-Allow-Origin', '*');
  res.header('Access-Control-Allow-Methods', 'GET,POST,PUT,PATCH,DELETE,OPTIONS');
  res.header('Access-Control-Allow-Headers', 'Content-Type, Authorization');
  if (req.method === 'OPTIONS') return res.sendStatus(204);
  next();
});

function ok(res, data, message = 'OK', status = 200) {
  return res.status(status).json({ success: true, message, data });
}

function fail(res, message, status = 400, code = 'BAD_REQUEST') {
  return res.status(status).json({ success: false, message, code });
}

function nextId(collection) {
  const list = collection.value() || [];
  return list.reduce((max, item) => Math.max(max, Number(item.id) || 0), 0) + 1;
}

function makeToken(user) {
  const header = Buffer.from(JSON.stringify({ alg: 'HS256', typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(JSON.stringify({
    sub: String(user.id),
    userId: user.id,
    email: user.email,
    exp: Math.floor(Date.now() / 1000) + 86400 * 7,
  })).toString('base64url');
  return `${header}.${payload}.mock-sig`;
}

function getAuthUser(req) {
  const auth = req.headers.authorization || '';
  if (!auth.startsWith('Bearer ')) return null;
  const token = auth.slice(7).trim();
  try {
    const parts = token.split('.');
    if (parts.length < 2) return null;
    const payload = JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8'));
    const uid = Number(payload.userId || payload.sub);
    return router.db.get('users').find({ id: uid }).value() || null;
  } catch {
    return null;
  }
}

function requireUser(req, res) {
  const user = getAuthUser(req);
  if (!user) {
    fail(res, 'Phiên đăng nhập không hợp lệ', 401, 'UNAUTHORIZED');
    return null;
  }
  return user;
}

function computeGroupBalances(groupId) {
  const db = router.db;
  const members = db.get('group_members').filter({ groupId }).value() || [];
  const expenses = db.get('expenses').filter({ groupId }).value() || [];
  const settlements = db.get('settlements').filter({ groupId }).value() || [];

  const balances = {};
  members.forEach((m) => { balances[m.userId] = 0; });

  for (const exp of expenses) {
    const payerId = Number(exp.payerId);
    const total = Number(exp.totalAmount) || 0;
    balances[payerId] = (balances[payerId] || 0) + total;
    for (const p of exp.participants || []) {
      const uid = Number(p.userId);
      balances[uid] = (balances[uid] || 0) - (Number(p.amount) || 0);
    }
  }

  for (const s of settlements) {
    if (s.status === 'CONFIRMED') {
      const amt = Number(s.amount) || 0;
      balances[Number(s.debtorId)] = (balances[Number(s.debtorId)] || 0) + amt;
      balances[Number(s.creditorId)] = (balances[Number(s.creditorId)] || 0) - amt;
    }
  }

  return balances;
}

function smartSettleProposals(groupId) {
  const db = router.db;
  const balances = computeGroupBalances(groupId);
  const users = db.get('users').value() || [];
  const nameOf = (id) => (users.find((u) => u.id === id) || {}).fullName || `User ${id}`;

  const debtors = [];
  const creditors = [];
  for (const [uidStr, bal] of Object.entries(balances)) {
    const uid = Number(uidStr);
    const rounded = Math.round(bal);
    if (rounded < -1) debtors.push({ userId: uid, amount: -rounded });
    else if (rounded > 1) creditors.push({ userId: uid, amount: rounded });
  }
  debtors.sort((a, b) => b.amount - a.amount);
  creditors.sort((a, b) => b.amount - a.amount);

  const proposals = [];
  let i = 0;
  let j = 0;
  while (i < debtors.length && j < creditors.length) {
    const d = debtors[i];
    const c = creditors[j];
    const amt = Math.min(d.amount, c.amount);
    if (amt > 0) {
      proposals.push({
        fromUserId: d.userId,
        fromUserName: nameOf(d.userId),
        toUserId: c.userId,
        toUserName: nameOf(c.userId),
        amount: amt,
      });
    }
    d.amount -= amt;
    c.amount -= amt;
    if (d.amount <= 1) i++;
    if (c.amount <= 1) j++;
  }
  return proposals;
}

function buildGroupDto(group, userId) {
  const db = router.db;
  const members = db.get('group_members').filter({ groupId: group.id }).value() || [];
  const myMember = members.find((m) => m.userId === userId);
  const balances = computeGroupBalances(group.id);
  const msgs = db.get('messages').filter({ groupId: group.id }).value() || [];
  const lastRead = myMember ? Number(myMember.lastReadMessageId || 0) : 0;
  const unread = msgs.filter((m) => m.id > lastRead && m.senderId !== userId).length;

  return {
    id: group.id,
    name: group.name,
    description: group.description,
    createdById: group.createdById,
    createdByName: group.createdByName,
    currentUserRole: myMember ? myMember.role : 'MEMBER',
    memberCount: members.length,
    inviteCode: group.inviteCode,
    userBalance: Math.round(balances[userId] || 0),
    unreadMessageCount: unread,
    createdAt: group.createdAt,
    updatedAt: group.updatedAt,
  };
}

// --- HEALTH & INDEX ---
server.get('/api', (req, res) =>
  ok(res, {
    status: 'UP',
    db: 'json-server (db.json)',
    endpoints: ['/api/health', '/api/auth/login', '/api/groups', '/api/users', '/api/expenses'],
  }),
);
server.get('/api/health', (req, res) => ok(res, { status: 'UP', db: 'json-server (db.json)' }));

// --- AUTH ---
server.post('/api/auth/login', (req, res) => {
  const { email, password } = req.body || {};
  const user = router.db.get('users').find({ email: String(email || '').trim() }).value();
  if (!user || user.password !== password) {
    return fail(res, 'Email hoặc mật khẩu không đúng', 401, 'INVALID_CREDENTIALS');
  }
  const token = makeToken(user);
  return ok(res, {
    accessToken: token,
    token,
    tokenType: 'Bearer',
    user: { id: user.id, fullName: user.fullName, email: user.email, phone: user.phone, avatarUrl: user.avatarUrl },
  });
});

server.post('/api/auth/register', (req, res) => {
  const { fullName, email, phone, password } = req.body || {};
  if (!email || !password || String(password).length < 8) {
    return fail(res, 'Email hợp lệ và mật khẩu tối thiểu 8 ký tự', 400);
  }
  const exists = router.db.get('users').find({ email: String(email).trim() }).value();
  if (exists) return fail(res, 'Email đã được sử dụng', 409, 'EMAIL_EXISTS');

  const id = nextId(router.db.get('users'));
  const newUser = {
    id,
    fullName: fullName || email.split('@')[0],
    email: String(email).trim(),
    phone: phone || null,
    password,
    avatarUrl: null,
    privacyPolicyAccepted: true,
    termsAccepted: true,
    reconsentRequired: false,
    createdAt: new Date().toISOString(),
  };
  router.db.get('users').push(newUser).write();
  return ok(res, { id: newUser.id, fullName: newUser.fullName, email: newUser.email }, 'Tạo tài khoản thành công', 201);
});

// --- USERS & PRIVACY ---
server.get('/api/users/me', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  return ok(res, {
    id: user.id,
    fullName: user.fullName,
    email: user.email,
    phone: user.phone,
    avatarUrl: user.avatarUrl,
    privacyPolicyAccepted: user.privacyPolicyAccepted !== false,
    termsAccepted: user.termsAccepted !== false,
    reconsentRequired: Boolean(user.reconsentRequired),
  });
});

server.patch('/api/users/me', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const { fullName, phone } = req.body || {};
  router.db.get('users').find({ id: user.id }).assign({
    ...(fullName ? { fullName } : {}),
    ...(phone !== undefined ? { phone } : {}),
  }).write();
  const updated = router.db.get('users').find({ id: user.id }).value();
  return ok(res, updated);
});

server.post('/api/users/me/consents', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  router.db.get('users').find({ id: user.id }).assign({
    privacyPolicyAccepted: true,
    termsAccepted: true,
    reconsentRequired: false,
  }).write();
  return ok(res, { reconsentRequired: false });
});

server.get('/api/users/me/data-export', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  return ok(res, {
    user: { id: user.id, fullName: user.fullName, email: user.email },
    exportedAt: new Date().toISOString(),
  });
});

server.post('/api/users/me/deletion', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const { password } = req.body || {};
  if (password && password !== user.password) {
    return fail(res, 'Mật khẩu không đúng', 400, 'WRONG_PASSWORD');
  }
  router.db.get('users').remove({ id: user.id }).write();
  return ok(res, null, 'Đã xoá tài khoản');
});

// --- SETTINGS ---
server.get('/api/v1/settings/user/:id', (req, res) => {
  const uid = Number(req.params.id);
  const s = router.db.get('user_settings').find({ userId: uid }).value() || {
    userId: uid,
    notifyOnGroupMessage: true,
    notifyOnSettlement: true,
    notifyOnDebtReminder: true,
    theme: 'LIGHT',
    language: 'vi',
  };
  return ok(res, s);
});

server.put('/api/v1/settings/user/:id', (req, res) => {
  const uid = Number(req.params.id);
  const existing = router.db.get('user_settings').find({ userId: uid }).value();
  if (existing) {
    router.db.get('user_settings').find({ userId: uid }).assign(req.body || {}).write();
  } else {
    router.db.get('user_settings').push({ userId: uid, ...(req.body || {}) }).write();
  }
  return ok(res, router.db.get('user_settings').find({ userId: uid }).value());
});

// --- GROUPS ---
server.get('/api/groups', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const myGroupIds = (router.db.get('group_members').filter({ userId: user.id }).value() || []).map((m) => m.groupId);
  const groups = (router.db.get('groups').value() || [])
    .filter((g) => myGroupIds.includes(g.id))
    .map((g) => buildGroupDto(g, user.id));
  return ok(res, groups);
});

server.post('/api/groups', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const { name, description } = req.body || {};
  if (!name || !String(name).trim()) return fail(res, 'Tên nhóm không được trống', 400);
  const id = nextId(router.db.get('groups'));
  const group = {
    id,
    name: String(name).trim(),
    description: description || '',
    inviteCode: `SD${id}${Math.random().toString(36).slice(2, 7).toUpperCase()}`,
    createdById: user.id,
    createdByName: user.fullName,
    createdAt: new Date().toISOString(),
    updatedAt: new Date().toISOString(),
  };
  router.db.get('groups').push(group).write();
  router.db.get('group_members').push({
    id: nextId(router.db.get('group_members')),
    groupId: id,
    userId: user.id,
    role: 'OWNER',
    lastReadMessageId: 0,
    joinedAt: new Date().toISOString(),
  }).write();
  return ok(res, buildGroupDto(group, user.id), 'Tạo nhóm thành công', 201);
});

server.post('/api/groups/join', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const code = String((req.body && (req.body.inviteCode || req.body.code)) || '').trim();
  const group = router.db.get('groups').find({ inviteCode: code }).value();
  if (!group) return fail(res, 'Mã mời không hợp lệ hoặc nhóm không tồn tại', 404);
  const already = router.db.get('group_members').find({ groupId: group.id, userId: user.id }).value();
  if (already) return fail(res, 'Bạn đã ở trong nhóm này rồi', 400);

  router.db.get('group_members').push({
    id: nextId(router.db.get('group_members')),
    groupId: group.id,
    userId: user.id,
    role: 'MEMBER',
    lastReadMessageId: 0,
    joinedAt: new Date().toISOString(),
  }).write();

  // Tạo thông báo cho thành viên cũ
  const others = (router.db.get('group_members').filter({ groupId: group.id }).value() || []).filter((m) => m.userId !== user.id);
  for (const m of others) {
    router.db.get('notifications').push({
      id: nextId(router.db.get('notifications')),
      userId: m.userId,
      title: 'Thành viên mới vào nhóm',
      content: `${user.fullName} đã tham gia nhóm "${group.name}"`,
      type: 'GROUP_MEMBER_JOINED',
      isRead: false,
      createdAt: new Date().toISOString(),
    }).write();
  }
  return ok(res, buildGroupDto(group, user.id));
});

server.get('/api/groups/:groupId/members', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const balances = computeGroupBalances(groupId);
  const users = router.db.get('users').value() || [];
  const members = (router.db.get('group_members').filter({ groupId }).value() || []).map((m) => {
    const u = users.find((x) => x.id === m.userId) || {};
    return {
      id: m.id,
      groupId,
      userId: m.userId,
      fullName: u.fullName || 'Thành viên',
      email: u.email || '',
      role: m.role,
      netBalance: Math.round(balances[m.userId] || 0),
      joinedAt: m.joinedAt,
    };
  });
  return ok(res, members);
});

server.delete('/api/groups/:groupId/members/me', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const balances = computeGroupBalances(groupId);
  if (Math.round(balances[user.id] || 0) !== 0) {
    return fail(res, 'Bạn cần tất toán hết công nợ trước khi rời nhóm', 400);
  }
  router.db.get('group_members').remove({ groupId, userId: user.id }).write();
  return ok(res, null);
});

// --- CHAT ---
server.get('/api/groups/:groupId/messages', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const afterId = Number(req.query.afterId || 0);
  const users = router.db.get('users').value() || [];
  const msgs = (router.db.get('messages').filter({ groupId }).value() || [])
    .filter((m) => m.id > afterId)
    .map((m) => {
      const u = users.find((x) => x.id === m.senderId) || {};
      return {
        id: m.id,
        groupId: m.groupId,
        senderId: m.senderId,
        senderName: m.senderName || u.fullName || 'Thành viên',
        content: m.content,
        clientMessageId: m.clientMessageId,
        createdAt: m.createdAt,
      };
    });
  return ok(res, msgs);
});

server.post('/api/groups/:groupId/messages', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const { content, clientMessageId } = req.body || {};
  if (!content || !String(content).trim() || String(content).length > 2000) {
    return fail(res, 'Nội dung tin nhắn không hợp lệ (1-2000 ký tự)', 400);
  }
  if (clientMessageId) {
    const dup = router.db.get('messages').find({ groupId, senderId: user.id, clientMessageId }).value();
    if (dup) return ok(res, dup);
  }
  const msg = {
    id: nextId(router.db.get('messages')),
    groupId,
    senderId: user.id,
    senderName: user.fullName,
    content: String(content).trim(),
    clientMessageId: clientMessageId || `c-${Date.now()}`,
    createdAt: new Date().toISOString(),
  };
  router.db.get('messages').push(msg).write();
  return ok(res, msg, 'Sent', 201);
});

server.post('/api/groups/:groupId/messages/read', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const lastReadMessageId = Number((req.body && req.body.lastReadMessageId) || 0);
  router.db.get('group_members').find({ groupId, userId: user.id }).assign({ lastReadMessageId }).write();
  return ok(res, null);
});

// --- EXPENSES ---
server.get('/api/v1/expenses/group/:groupId', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const list = (router.db.get('expenses').filter({ groupId }).value() || []).slice().reverse();
  return ok(res, list);
});

server.post('/api/v1/expenses', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const body = req.body || {};
  const totalAmount = Number(body.totalAmount || 0);
  if (totalAmount <= 0 || !body.title) {
    return fail(res, 'Số tiền phải > 0 và tên khoản chi không được trống', 400);
  }
  const users = router.db.get('users').value() || [];
  const payerId = Number(body.payerId || user.id);
  const payer = users.find((u) => u.id === payerId);
  const expense = {
    id: nextId(router.db.get('expenses')),
    groupId: Number(body.groupId),
    title: String(body.title).trim(),
    categoryId: body.categoryId || 1,
    categoryName: body.categoryName || 'Ăn uống',
    payerId,
    payerName: payer ? payer.fullName : user.fullName,
    totalAmount,
    splitType: body.splitType || 'EQUAL',
    expenseDate: body.expenseDate || new Date().toISOString().slice(0, 10),
    note: body.note || '',
    participants: body.participants || [],
    items: body.items || [],
    createdAt: new Date().toISOString(),
  };
  router.db.get('expenses').push(expense).write();
  return ok(res, expense, 'Đã lưu khoản chi', 201);
});

server.delete('/api/v1/expenses/:id', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const id = Number(req.params.id);
  router.db.get('expenses').remove({ id }).write();
  return ok(res, null, 'Đã xoá khoản chi');
});

// --- DEBTS, SMART SETTLEMENT, STATS & SETTLEMENTS ---
server.get('/api/groups/:groupId/debts', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const proposals = smartSettleProposals(groupId);
  const toPayList = proposals.filter((p) => p.fromUserId === user.id);
  const toReceiveList = proposals.filter((p) => p.toUserId === user.id);
  const totalToPay = toPayList.reduce((s, p) => s + p.amount, 0);
  const totalToReceive = toReceiveList.reduce((s, p) => s + p.amount, 0);
  return ok(res, { totalToPay, totalToReceive, netBalance: totalToReceive - totalToPay, toPayList, toReceiveList });
});

server.get('/api/groups/:groupId/smart-settlement', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const proposals = smartSettleProposals(groupId);
  const rawCount = (router.db.get('expenses').filter({ groupId }).value() || []).length;
  return ok(res, { beforeCount: Math.max(rawCount, proposals.length), afterCount: proposals.length, proposals });
});

server.get('/api/groups/:groupId/stats', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const expenses = router.db.get('expenses').filter({ groupId }).value() || [];
  const totalAmount = expenses.reduce((s, e) => s + (Number(e.totalAmount) || 0), 0);
  return ok(res, { totalAmount, expenseCount: expenses.length, byCategory: [], byMember: [] });
});

server.get('/api/groups/:groupId/settlements', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const list = (router.db.get('settlements').filter({ groupId }).value() || []).slice().reverse();
  return ok(res, list);
});

server.post('/api/groups/:groupId/settlements', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const groupId = Number(req.params.groupId);
  const body = req.body || {};
  const s = {
    id: nextId(router.db.get('settlements')),
    groupId,
    debtorId: Number(body.debtorId || user.id),
    creditorId: Number(body.creditorId),
    amount: Number(body.amount || 0),
    status: 'PENDING',
    paymentMethod: body.paymentMethod || 'BANK_TRANSFER',
    requestedAt: new Date().toISOString(),
  };
  router.db.get('settlements').push(s).write();
  return ok(res, s, 'Created', 201);
});

server.put('/api/groups/:groupId/settlements/:id/pay', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const id = Number(req.params.id);
  router.db.get('settlements').find({ id }).assign({
    status: 'PAID',
    paymentMethod: (req.body && req.body.paymentMethod) || 'BANK_TRANSFER',
    paidAt: new Date().toISOString(),
  }).write();
  return ok(res, router.db.get('settlements').find({ id }).value());
});

server.put('/api/groups/:groupId/settlements/:id/confirm', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const id = Number(req.params.id);
  router.db.get('settlements').find({ id }).assign({
    status: 'CONFIRMED',
    confirmedAt: new Date().toISOString(),
  }).write();
  return ok(res, router.db.get('settlements').find({ id }).value());
});

// --- NOTIFICATIONS ---
server.get('/api/notifications', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const list = (router.db.get('notifications').filter({ userId: user.id }).value() || []).slice().reverse();
  return ok(res, list);
});

server.patch('/api/notifications/:id/read', (req, res) => {
  const user = requireUser(req, res);
  if (!user) return;
  const id = Number(req.params.id);
  router.db.get('notifications').find({ id, userId: user.id }).assign({ isRead: true }).write();
  return ok(res, router.db.get('notifications').find({ id }).value());
});

server.post('/api/notifications/fcm-token', (req, res) => ok(res, null));
server.delete('/api/notifications/fcm-token', (req, res) => ok(res, null));

// Fallback sang router mặc định của json-server cho các resource trực tiếp trong db.json
server.use('/api', router);

const PORT = process.env.PORT || 8081;
server.listen(PORT, '0.0.0.0', () => {
  console.log(`SplitDebt JSON Server running at http://localhost:${PORT}/api (db.json)`);
});

