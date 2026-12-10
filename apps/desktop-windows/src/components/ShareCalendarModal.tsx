import React, { useCallback, useEffect, useMemo, useState } from 'react';
import type {
  Calendar,
  CalendarInvitation,
  CalendarMember,
  CalendarRole,
  Profile,
} from '@cal-widget/shared';
import {
  addCalendarMemberDirect,
  createCalendarInvitation,
  fetchCalendarInvitations,
  fetchProfilesByIds,
  listRegisteredUsers,
  revokeCalendarInvitation,
  updateCalendarMemberDisplay,
  updateCalendarMemberRoleOrStatus,
} from '../lib/supabase.ts';

interface ShareCalendarModalProps {
  calendar: Calendar;
  members: readonly CalendarMember[];
  userId: string | null;
  onMemberUpdated: (member: CalendarMember) => void;
  onOpenAuthModal: () => void;
  onClose: () => void;
}

const ROLE_LABELS: Record<CalendarRole, string> = {
  owner: '소유자',
  editor: '편집자',
  viewer: '뷰어',
};

export function ShareCalendarModal({
  calendar,
  members,
  userId,
  onMemberUpdated,
  onOpenAuthModal,
  onClose,
}: ShareCalendarModalProps) {
  const calendarMembers = useMemo(
    () => members.filter((m) => m.calendar_id === calendar.id && m.deleted_at === null),
    [members, calendar.id]
  );

  const myMember = useMemo(
    () => (userId ? calendarMembers.find((m) => m.user_id === userId) ?? null : null),
    [calendarMembers, userId]
  );

  const isOwner = Boolean(
    userId && (myMember?.role === 'owner' || calendar.user_id === userId)
  );
  const activeOwnerCount = useMemo(
    () => calendarMembers.filter((m) => m.role === 'owner').length,
    [calendarMembers]
  );

  const [profiles, setProfiles] = useState<Map<string, Profile>>(new Map());
  const [registeredUsers, setRegisteredUsers] = useState<Profile[]>([]);
  const [invitations, setInvitations] = useState<CalendarInvitation[]>([]);
  const [directRole, setDirectRole] = useState<Exclude<CalendarRole, 'owner'>>('editor');
  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteRole, setInviteRole] = useState<Exclude<CalendarRole, 'owner'>>('editor');
  const [maxUses, setMaxUses] = useState<number>(1);
  const [expiresDays, setExpiresDays] = useState<number>(7);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);

  const [myColorOverride, setMyColorOverride] = useState<string>(myMember?.color_override ?? '');
  const [myNotifyOnChange, setMyNotifyOnChange] = useState<boolean>(
    myMember?.notify_on_change ?? true
  );

  useEffect(() => {
    setMyColorOverride(myMember?.color_override ?? '');
    setMyNotifyOnChange(myMember?.notify_on_change ?? true);
  }, [myMember?.color_override, myMember?.notify_on_change]);

  const loadShareDetails = useCallback(async () => {
    if (!userId) return;
    try {
      const userIds = calendarMembers.map((m) => m.user_id);
      const [profileList, inviteList, userDirList] = await Promise.all([
        fetchProfilesByIds(userIds),
        isOwner ? fetchCalendarInvitations(calendar.id) : Promise.resolve([]),
        isOwner ? listRegisteredUsers() : Promise.resolve([]),
      ]);
      setProfiles(new Map(profileList.map((p) => [p.id, p])));
      setInvitations(inviteList);
      setRegisteredUsers(userDirList);
    } catch (err) {
      console.error('Failed to load share details:', err);
    }
  }, [userId, calendarMembers, isOwner, calendar.id]);

  useEffect(() => {
    void loadShareDetails();
  }, [loadShareDetails]);

  const handleSaveMyDisplay = async () => {
    if (!myMember) return;
    setErrorMessage(null);
    setStatusMessage(null);
    try {
      const updated = await updateCalendarMemberDisplay({
        id: myMember.id,
        is_visible: myMember.is_visible,
        color_override: myColorOverride.trim() || null,
        sort_order: myMember.sort_order,
        notify_on_change: myNotifyOnChange,
      });
      if (updated) {
        onMemberUpdated(updated);
        setStatusMessage('내 캘린더 표시 설정을 저장했습니다.');
      }
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : '표시 설정 저장에 실패했습니다.');
    }
  };

  const handleAddDirectMember = async (target: Profile) => {
    if (!userId || !isOwner) return;
    setErrorMessage(null);
    setStatusMessage(null);
    setIsBusy(true);
    try {
      const added = await addCalendarMemberDirect({
        calendarId: calendar.id,
        targetUserId: target.id,
        role: directRole,
      });
      if (added) {
        onMemberUpdated(added);
        setStatusMessage(
          `${target.display_name || target.email || '선택한 사용자'}님을 공유 멤버로 추가했습니다.`
        );
        await loadShareDetails();
      }
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : '멤버 직접 추가에 실패했습니다.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleCreateInvitation = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!userId || !isOwner) return;
    setErrorMessage(null);
    setStatusMessage(null);
    setIsBusy(true);
    try {
      const created = await createCalendarInvitation({
        calendarId: calendar.id,
        invitedBy: userId,
        role: inviteRole,
        invitedEmail: inviteEmail.trim() || null,
        maxUses,
        expiresInDays: expiresDays,
      });
      setInvitations((prev) => [created, ...prev]);
      setInviteEmail('');
      setStatusMessage('새 초대 링크를 생성했습니다.');
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : '초대 생성에 실패했습니다.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleRevoke = async (invitationId: string) => {
    setErrorMessage(null);
    try {
      await revokeCalendarInvitation(invitationId);
      setInvitations((prev) => prev.filter((inv) => inv.id !== invitationId));
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : '초대 취소에 실패했습니다.');
    }
  };

  const handleRoleChange = async (member: CalendarMember, nextRole: CalendarRole) => {
    setErrorMessage(null);
    if (member.role === 'owner' && nextRole !== 'owner' && activeOwnerCount <= 1) {
      setErrorMessage('마지막 활성 소유자는 강등할 수 없습니다.');
      return;
    }
    try {
      const updated = await updateCalendarMemberRoleOrStatus({
        memberId: member.id,
        role: nextRole,
      });
      if (updated) onMemberUpdated(updated);
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : '권한 변경에 실패했습니다.');
    }
  };

  const handleRemoveMember = async (member: CalendarMember) => {
    setErrorMessage(null);
    if (member.role === 'owner' && activeOwnerCount <= 1) {
      setErrorMessage('마지막 활성 소유자는 내보낼 수 없습니다.');
      return;
    }
    try {
      const updated = await updateCalendarMemberRoleOrStatus({
        memberId: member.id,
        deletedAt: new Date().toISOString(),
      });
      if (updated) onMemberUpdated(updated);
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : '멤버 제거에 실패했습니다.');
    }
  };

  const handleCopyInvite = async (inv: CalendarInvitation, asLink: boolean) => {
    const text = asLink
      ? `${window.location.origin}/?invite=${inv.invite_token}`
      : inv.invite_token;
    try {
      await navigator.clipboard.writeText(text);
      setCopiedId(inv.id + (asLink ? '-link' : '-token'));
      window.setTimeout(() => setCopiedId(null), 1800);
    } catch {
      setStatusMessage(`복사 내용: ${text}`);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="detail-modal share-modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h3>👥 캘린더 공유 · {calendar.name}</h3>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="닫기">
            ✕
          </button>
        </div>

        {!userId ? (
          <div className="form-section">
            <p className="field-hint">
              가족·공유 캘린더 멤버 관리 및 초대 기능은 Supabase 계정 로그인 후 사용할 수 있습니다.
            </p>
            <div className="modal-footer-right">
              <button
                type="button"
                className="primary-btn"
                onClick={() => {
                  onClose();
                  onOpenAuthModal();
                }}
              >
                로그인/동기화 열기
              </button>
            </div>
          </div>
        ) : (
          <div className="detail-form">
            {myMember && (
              <div className="form-section share-card">
                <span className="field-label">내 표시 및 알림 설정</span>
                <div className="inline-input">
                  <input
                    type="color"
                    value={myColorOverride || calendar.color}
                    onChange={(e) => setMyColorOverride(e.target.value)}
                    title="개인 색상 오버라이드"
                  />
                  <button type="button" onClick={() => setMyColorOverride('')}>
                    기본색
                  </button>
                  <label className="checkbox-inline">
                    <input
                      type="checkbox"
                      checked={myNotifyOnChange}
                      onChange={(e) => setMyNotifyOnChange(e.target.checked)}
                    />
                    변경 시 푸시 알림
                  </label>
                  <button type="button" className="primary-btn" onClick={() => void handleSaveMyDisplay()}>
                    적용
                  </button>
                </div>
              </div>
            )}

            <div className="form-section share-card">
              <span className="field-label">참여 멤버 ({calendarMembers.length}명)</span>
              <div className="member-list">
                {calendarMembers.map((member) => {
                  const profile = profiles.get(member.user_id);
                  const displayName =
                    profile?.display_name || profile?.email || member.user_id.slice(0, 8);
                  const isMe = member.user_id === userId;

                  return (
                    <div key={member.id} className="member-row">
                      <div className="member-info">
                        <span className="member-name">
                          {displayName} {isMe ? '(나)' : ''}
                        </span>
                        {profile?.email && <span className="field-hint">{profile.email}</span>}
                      </div>
                      <div className="member-actions">
                        {isOwner ? (
                          <>
                            <select
                              value={member.role}
                              onChange={(e) =>
                                void handleRoleChange(member, e.target.value as CalendarRole)
                              }
                            >
                              <option value="owner">소유자</option>
                              <option value="editor">편집자</option>
                              <option value="viewer">뷰어</option>
                            </select>
                            {!isMe && (
                              <button
                                type="button"
                                className="danger-btn"
                                onClick={() => void handleRemoveMember(member)}
                              >
                                내보내기
                              </button>
                            )}
                          </>
                        ) : (
                          <span className="cal-badge">{ROLE_LABELS[member.role]}</span>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>

            {isOwner && (
              <>
                <div className="form-section share-card">
                  <div className="inline-input" style={{ justifyContent: 'space-between' }}>
                    <span className="field-label">가입된 사용자에서 바로 추가</span>
                    <select
                      value={directRole}
                      onChange={(e) =>
                        setDirectRole(e.target.value as Exclude<CalendarRole, 'owner'>)
                      }
                    >
                      <option value="editor">편집자 (추가·수정 가능)</option>
                      <option value="viewer">뷰어 (읽기 전용)</option>
                    </select>
                  </div>
                  <div className="member-list">
                    {(() => {
                      const activeIds = new Set(calendarMembers.map((m) => m.user_id));
                      const available = registeredUsers.filter(
                        (u) => u.id !== userId && !activeIds.has(u.id)
                      );
                      if (available.length === 0) {
                        return (
                          <span className="field-hint">
                            아직 추가할 다른 가입자가 없습니다. 가족/지인이 CalWidget에 Google 로그인하면 여기에 자동으로 표시됩니다.
                          </span>
                        );
                      }
                      return available.map((u) => (
                        <div key={u.id} className="member-row">
                          <div className="member-info">
                            <span className="member-name">
                              {u.display_name || u.email || u.id.slice(0, 8)}
                            </span>
                            {u.email && <span className="field-hint">{u.email}</span>}
                          </div>
                          <button
                            type="button"
                            className="primary-btn"
                            disabled={isBusy}
                            onClick={() => void handleAddDirectMember(u)}
                          >
                            바로 추가
                          </button>
                        </div>
                      ));
                    })()}
                  </div>
                </div>

                <form className="form-section share-card" onSubmit={(e) => void handleCreateInvitation(e)}>
                  <span className="field-label">새 초대 만들기</span>
                  <div className="form-grid-2">
                    <input
                      type="email"
                      placeholder="초대 이메일 (비워두면 링크 초대)"
                      value={inviteEmail}
                      onChange={(e) => setInviteEmail(e.target.value)}
                    />
                    <select
                      value={inviteRole}
                      onChange={(e) =>
                        setInviteRole(e.target.value as Exclude<CalendarRole, 'owner'>)
                      }
                    >
                      <option value="editor">편집자 (추가·수정 가능)</option>
                      <option value="viewer">뷰어 (읽기 전용)</option>
                    </select>
                  </div>
                  <div className="inline-input">
                    <select
                      value={maxUses}
                      onChange={(e) => setMaxUses(Number(e.target.value))}
                    >
                      <option value={1}>1회 사용</option>
                      <option value={5}>최대 5명</option>
                      <option value={10}>최대 10명</option>
                    </select>
                    <select
                      value={expiresDays}
                      onChange={(e) => setExpiresDays(Number(e.target.value))}
                    >
                      <option value={7}>7일 후 만료</option>
                      <option value={30}>30일 후 만료</option>
                    </select>
                    <button type="submit" className="primary-btn" disabled={isBusy}>
                      {isBusy ? '생성 중...' : '초대 링크 생성'}
                    </button>
                  </div>
                </form>

                {invitations.length > 0 && (
                  <div className="form-section share-card">
                    <span className="field-label">활성 초대 목록</span>
                    <div className="invite-list">
                      {invitations.map((inv) => {
                        const used = inv.use_count ?? 0;
                        const max = inv.max_uses ?? 1;
                        const isExhausted = used >= max || Date.parse(inv.expires_at) <= Date.now();
                        return (
                          <div key={inv.id} className="invite-row">
                            <div className="invite-meta">
                              <span>
                                {inv.invited_email ? `✉ ${inv.invited_email}` : '🔗 링크 초대'} ·{' '}
                                {ROLE_LABELS[inv.role]}
                              </span>
                              <span className="field-hint">
                                사용 {used}/{max} · 만료 {inv.expires_at.slice(0, 10)}
                                {isExhausted ? ' (만료/소진)' : ''}
                              </span>
                            </div>
                            <div className="invite-actions">
                              <button
                                type="button"
                                onClick={() => void handleCopyInvite(inv, true)}
                              >
                                {copiedId === `${inv.id}-link` ? '복사됨!' : '링크 복사'}
                              </button>
                              <button
                                type="button"
                                onClick={() => void handleCopyInvite(inv, false)}
                              >
                                {copiedId === `${inv.id}-token` ? '복사됨!' : '토큰'}
                              </button>
                              <button
                                type="button"
                                className="danger-btn"
                                onClick={() => void handleRevoke(inv.id)}
                              >
                                취소
                              </button>
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  </div>
                )}
              </>
            )}

            {statusMessage && <p className="field-hint">{statusMessage}</p>}
            {errorMessage && <p className="auth-error">{errorMessage}</p>}
          </div>
        )}
      </div>
    </div>
  );
}
