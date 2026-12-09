import React, { useState } from 'react';
import { extractInviteToken } from '@cal-widget/shared';
import { acceptCalendarInvitation, type PendingInvitationItem } from '../lib/supabase.ts';

interface JoinCalendarModalProps {
  userId: string | null;
  pendingInvitations: readonly PendingInvitationItem[];
  initialTokenInput?: string;
  onJoinedCalendar: (calendarId: string) => Promise<void> | void;
  onOpenAuthModal: () => void;
  onClose: () => void;
}

export function JoinCalendarModal({
  userId,
  pendingInvitations,
  initialTokenInput = '',
  onJoinedCalendar,
  onOpenAuthModal,
  onClose,
}: JoinCalendarModalProps) {
  const [tokenInput, setTokenInput] = useState(initialTokenInput);
  const [isBusy, setIsBusy] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const handleAcceptToken = async (rawToken: string) => {
    const token = extractInviteToken(rawToken);
    if (!token) {
      setErrorMessage('유효한 초대 링크 또는 토큰을 입력해 주세요.');
      return;
    }

    setErrorMessage(null);
    setIsBusy(true);
    try {
      const calendarId = await acceptCalendarInvitation(token);
      await onJoinedCalendar(calendarId);
      onClose();
    } catch (err) {
      setErrorMessage(err instanceof Error ? err.message : '초대 수락에 실패했습니다.');
    } finally {
      setIsBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="auth-modal join-modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h3>📩 공유 캘린더 초대 수락</h3>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="닫기">
            ✕
          </button>
        </div>

        {!userId ? (
          <div className="form-section">
            <p className="field-hint">
              초대를 수락하려면 먼저 Supabase 계정에 로그인해야 합니다.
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
                로그인하기
              </button>
            </div>
          </div>
        ) : (
          <div className="detail-form">
            {pendingInvitations.length > 0 && (
              <div className="form-section share-card">
                <span className="field-label">내 이메일로 도착한 초대</span>
                <div className="invite-list">
                  {pendingInvitations.map((inv) => (
                    <div key={inv.id} className="invite-row">
                      <div className="invite-meta">
                        <span>{inv.calendar_name}</span>
                        <span className="field-hint">
                          초대자: {inv.inviter_name} · 권한: {inv.role === 'editor' ? '편집자' : '뷰어'}
                        </span>
                      </div>
                      <button
                        type="button"
                        className="primary-btn"
                        disabled={isBusy}
                        onClick={() => void handleAcceptToken(inv.invite_token)}
                      >
                        수락
                      </button>
                    </div>
                  ))}
                </div>
              </div>
            )}

            <div className="form-section">
              <span className="field-label">초대 링크 또는 토큰 직접 입력</span>
              <div className="inline-input">
                <input
                  type="text"
                  placeholder="https://.../?invite=... 또는 토큰"
                  value={tokenInput}
                  onChange={(e) => setTokenInput(e.target.value)}
                />
                <button
                  type="button"
                  className="primary-btn"
                  disabled={isBusy || !tokenInput.trim()}
                  onClick={() => void handleAcceptToken(tokenInput)}
                >
                  참여
                </button>
              </div>
            </div>

            {errorMessage && <p className="auth-error">{errorMessage}</p>}
          </div>
        )}
      </div>
    </div>
  );
}
