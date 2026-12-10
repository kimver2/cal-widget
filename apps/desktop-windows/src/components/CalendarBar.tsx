import React, { useMemo, useState } from 'react';
import {
  activeRecords,
  canDeleteCalendar,
  type Calendar,
  type CalendarKind,
  type CalendarMember,
} from '@cal-widget/shared';
import { IconEdit, IconMail, IconPlus, IconUsers } from './Icons.tsx';

interface CalendarBarProps {
  calendars: readonly Calendar[];
  members: readonly CalendarMember[];
  userId: string | null;
  pendingInviteCount: number;
  isCalendarVisible: (cal: Calendar) => boolean;
  onToggleVisibility: (cal: Calendar) => Promise<void> | void;
  onSaveCalendar: (calendar: Calendar, isNew: boolean) => Promise<void> | void;
  onDeleteCalendar: (calendar: Calendar) => Promise<void> | void;
  onOpenShareModal: (cal: Calendar) => void;
  onOpenJoinModal: () => void;
}

const KIND_LABELS: Record<CalendarKind, string> = {
  personal: '개인',
  family: '가족',
  shared: '공유',
};

const CAL_COLOR_PRESETS = ['#4F8EF7', '#10B981', '#F59E0B', '#EF4444', '#8B5CF6', '#EC4899'];

export function CalendarBar({
  calendars,
  members,
  userId,
  pendingInviteCount,
  isCalendarVisible,
  onToggleVisibility,
  onSaveCalendar,
  onDeleteCalendar,
  onOpenShareModal,
  onOpenJoinModal,
}: CalendarBarProps) {
  const activeCalendars = useMemo(() => activeRecords(calendars), [calendars]);
  const [editingCalendar, setEditingCalendar] = useState<Calendar | null>(null);
  const [isCreating, setIsCreating] = useState(false);

  const [name, setName] = useState('');
  const [color, setColor] = useState('#4F8EF7');
  const [kind, setKind] = useState<CalendarKind>('personal');
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [isDeleting, setIsDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const getRole = (cal: Calendar) => {
    if (!userId) return 'owner' as const;
    const m = members.find(
      (item) => item.calendar_id === cal.id && item.user_id === userId && item.deleted_at === null
    );
    return m?.role ?? (cal.user_id === userId ? 'owner' : 'viewer');
  };

  const getEffectiveColor = (cal: Calendar) => {
    if (!userId) return cal.color;
    const override = members.find(
      (item) => item.calendar_id === cal.id && item.user_id === userId && item.deleted_at === null
    )?.color_override;
    return override || cal.color;
  };

  const openCreateModal = () => {
    setEditingCalendar(null);
    setName('');
    setColor('#4F8EF7');
    setKind('personal');
    setConfirmDelete(false);
    setIsDeleting(false);
    setDeleteError(null);
    setIsCreating(true);
  };

  const openEditModal = (cal: Calendar) => {
    setIsCreating(false);
    setEditingCalendar(cal);
    setName(cal.name);
    setColor(cal.color);
    setKind(cal.kind);
    setConfirmDelete(false);
    setIsDeleting(false);
    setDeleteError(null);
  };

  const closeModal = () => {
    setIsCreating(false);
    setEditingCalendar(null);
    setConfirmDelete(false);
    setIsDeleting(false);
    setDeleteError(null);
  };

  const deleteCheck = editingCalendar
    ? canDeleteCalendar({
        calendar: editingCalendar,
        activeCalendars,
        userId,
        role: getRole(editingCalendar),
      })
    : { allowed: false };

  const handleConfirmDelete = async () => {
    if (!editingCalendar || !deleteCheck.allowed || isDeleting) return;
    setIsDeleting(true);
    setDeleteError(null);
    try {
      await onDeleteCalendar(editingCalendar);
      closeModal();
    } catch (err) {
      setDeleteError(err instanceof Error ? err.message : '캘린더 삭제에 실패했습니다.');
      setIsDeleting(false);
    }
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    const nowIso = new Date().toISOString();

    if (isCreating) {
      const created: Calendar = {
        id: crypto.randomUUID(),
        user_id: userId ?? 'local',
        name: name.trim(),
        color,
        kind,
        is_default: activeCalendars.length === 0,
        is_visible: true,
        sort_order: activeCalendars.length,
        created_at: nowIso,
        updated_at: nowIso,
        deleted_at: null,
      };
      await onSaveCalendar(created, true);
    } else if (editingCalendar) {
      const updated: Calendar = {
        ...editingCalendar,
        name: name.trim(),
        color,
        kind,
        updated_at: nowIso,
      };
      await onSaveCalendar(updated, false);
    }
    closeModal();
  };

  return (
    <>
      <div className="calendar-bar">
        <div className="calendar-chips">
          {activeCalendars.map((cal) => {
            const visible = isCalendarVisible(cal);
            const role = getRole(cal);
            const effectiveColor = getEffectiveColor(cal);
            return (
              <div
                key={cal.id}
                className={`cal-chip ${visible ? 'visible' : 'hidden'}`}
              >
                <button
                  type="button"
                  className="cal-chip-toggle"
                  onClick={() => void onToggleVisibility(cal)}
                  title={visible ? '캘린더 숨기기' : '캘린더 표시'}
                >
                  <span className="cal-dot" style={{ backgroundColor: effectiveColor }} />
                  <span className="cal-name">{cal.name}</span>
                  {cal.kind !== 'personal' && (
                    <span className="cal-badge">{KIND_LABELS[cal.kind]}</span>
                  )}
                  {role === 'viewer' && <span className="cal-badge">읽기</span>}
                </button>
                <button
                  type="button"
                  className="cal-edit-btn"
                  onClick={() => onOpenShareModal(cal)}
                  aria-label={`${cal.name} 공유 및 멤버`}
                  title="공유 및 멤버 관리"
                >
                  <IconUsers size={13} />
                </button>
                {role === 'owner' && (
                  <button
                    type="button"
                    className="cal-edit-btn"
                    onClick={() => openEditModal(cal)}
                    aria-label={`${cal.name} 편집`}
                    title="캘린더 편집"
                  >
                    <IconEdit size={13} />
                  </button>
                )}
              </div>
            );
          })}
        </div>
        <div className="cal-bar-actions">
          <button type="button" className="cal-add-btn" onClick={onOpenJoinModal}>
            <IconMail size={13} />
            <span>초대{pendingInviteCount > 0 ? ` (${pendingInviteCount})` : ''}</span>
          </button>
          <button type="button" className="cal-add-btn" onClick={openCreateModal}>
            <IconPlus size={13} />
            <span>캘린더</span>
          </button>
        </div>
      </div>

      {(isCreating || editingCalendar) && (
        <div className="modal-backdrop">
          <div className="auth-modal" onClick={(e) => e.stopPropagation()}>
            <h3>{isCreating ? '새 캘린더 만들기' : '캘린더 편집'}</h3>
            <form className="detail-form" onSubmit={(e) => void handleSave(e)}>
              <div className="form-row">
                <label className="field-label">이름</label>
                <input
                  type="text"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="예: 가족 일정"
                  autoFocus
                />
              </div>

              <div className="form-row">
                <label className="field-label">종류</label>
                <select value={kind} onChange={(e) => setKind(e.target.value as CalendarKind)}>
                  <option value="personal">개인</option>
                  <option value="family">가족</option>
                  <option value="shared">공유</option>
                </select>
              </div>

              <div className="form-row">
                <label className="field-label">색상</label>
                <div className="color-picker-row">
                  {CAL_COLOR_PRESETS.map((hex) => (
                    <button
                      key={hex}
                      type="button"
                      className={`color-swatch ${color === hex ? 'selected' : ''}`}
                      style={{ backgroundColor: hex }}
                      onClick={() => setColor(hex)}
                    />
                  ))}
                  <input type="color" value={color} onChange={(e) => setColor(e.target.value)} />
                </div>
              </div>

              {editingCalendar && confirmDelete && (
                <div
                  style={{
                    padding: '10px 12px',
                    borderRadius: '8px',
                    border: '1px solid rgba(239, 68, 68, 0.45)',
                    background: 'rgba(239, 68, 68, 0.12)',
                    fontSize: '12px',
                    lineHeight: 1.5,
                  }}
                >
                  <div>
                    &apos;{editingCalendar.name}&apos; 캘린더를 삭제하시겠습니까? 이 캘린더의 일정도 달력과 알림에서 숨겨집니다.
                  </div>
                  {deleteError && (
                    <div style={{ color: '#fca5a5', marginTop: '4px' }}>{deleteError}</div>
                  )}
                  <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '6px', marginTop: '8px' }}>
                    <button
                      type="button"
                      onClick={() => {
                        setConfirmDelete(false);
                        setDeleteError(null);
                      }}
                      disabled={isDeleting}
                    >
                      취소
                    </button>
                    <button
                      type="button"
                      className="danger-btn"
                      onClick={() => void handleConfirmDelete()}
                      disabled={isDeleting}
                    >
                      {isDeleting ? '삭제 중...' : '삭제 확인'}
                    </button>
                  </div>
                </div>
              )}

              {editingCalendar && !deleteCheck.allowed && deleteCheck.reason && (
                <div style={{ fontSize: '11px', opacity: 0.75 }}>{deleteCheck.reason}</div>
              )}

              <div className="modal-footer">
                <div className="modal-footer-left">
                  {editingCalendar && !confirmDelete && (
                    <button
                      type="button"
                      className="danger-btn"
                      disabled={!deleteCheck.allowed || isDeleting}
                      title={deleteCheck.reason ?? '캘린더 삭제'}
                      onClick={() => {
                        setDeleteError(null);
                        setConfirmDelete(true);
                      }}
                    >
                      삭제
                    </button>
                  )}
                </div>
                <div className="modal-footer-right">
                  <button type="button" onClick={closeModal} disabled={isDeleting}>
                    취소
                  </button>
                  <button type="submit" className="primary-btn" disabled={isDeleting}>
                    저장
                  </button>
                </div>
              </div>
            </form>
          </div>
        </div>
      )}
    </>
  );
}
