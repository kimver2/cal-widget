import React, { useMemo, useState } from 'react';
import {
  activeRecords,
  buildBabyMilestonesAndVaccines,
  formatBabyAgeLabel,
  summarizeBabyLogsForDate,
  toLocalDateKey,
  type BabyLog,
  type BabyProfile,
  type DiaperKind,
} from '@cal-widget/shared';

interface BabyCareModalProps {
  profiles: readonly BabyProfile[];
  logs: readonly BabyLog[];
  userId: string | null;
  authorName: string;
  onSaveProfile: (profile: BabyProfile) => Promise<void> | void;
  onRegisterMilestones: (babyName: string, birthDate: string) => Promise<number>;
  onSaveLog: (log: BabyLog) => Promise<void> | void;
  onClose: () => void;
}

function formatElapsed(iso: string): string {
  const mins = Math.max(0, Math.round((Date.now() - Date.parse(iso)) / 60_000));
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  if (h > 0) return `${h}시간 ${m}분 전`;
  if (m > 0) return `${m}분 전`;
  return '방금 전';
}

function formatHm(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

export function BabyCareModal({
  profiles,
  logs,
  userId,
  authorName,
  onSaveProfile,
  onRegisterMilestones,
  onSaveLog,
  onClose,
}: BabyCareModalProps) {
  const activeProfile = activeRecords(profiles)[0] ?? null;
  const todayKey = toLocalDateKey(new Date());
  const [selectedDateKey, setSelectedDateKey] = useState(todayKey);

  const [babyNameInput, setBabyNameInput] = useState(activeProfile?.name ?? '신유하');
  const [birthDateInput, setBirthDateInput] = useState(
    activeProfile?.birth_date ?? '2026-02-11'
  );
  const [genderInput, setGenderInput] = useState<'female' | 'male'>(
    activeProfile?.gender === 'male' ? 'male' : 'female'
  );
  const [showProfileEdit, setShowProfileEdit] = useState(!activeProfile);

  const [feedMl, setFeedMl] = useState('120');
  const [foodInput, setFoodInput] = useState('');
  const [tempInput, setTempInput] = useState('');
  const [memoInput, setMemoInput] = useState('');
  const [statusMsg, setStatusMsg] = useState<string | null>(null);

  const summary = useMemo(
    () => summarizeBabyLogsForDate(logs, selectedDateKey),
    [logs, selectedDateKey]
  );

  const dayLogs = useMemo(
    () =>
      activeRecords(logs)
        .filter((l) => toLocalDateKey(new Date(l.started_at)) === selectedDateKey)
        .sort((a, b) => Date.parse(b.started_at) - Date.parse(a.started_at)),
    [logs, selectedDateKey]
  );

  const ageLabel = activeProfile
    ? formatBabyAgeLabel(activeProfile.name, activeProfile.birth_date, todayKey)
    : null;

  const createLog = async (patch: Partial<BabyLog> & { category: BabyLog['category'] }) => {
    const nowIso = new Date().toISOString();
    const entity: BabyLog = {
      id: crypto.randomUUID(),
      baby_id: activeProfile?.id ?? null,
      category: patch.category,
      started_at: patch.started_at ?? nowIso,
      ended_at: patch.ended_at ?? null,
      amount_ml: patch.amount_ml ?? null,
      temperature: patch.temperature ?? null,
      food_text: patch.food_text ?? null,
      diaper_kind: patch.diaper_kind ?? null,
      memo: patch.memo ?? '',
      recorded_by: userId ?? 'local',
      recorded_by_name: authorName || '부모',
      created_at: nowIso,
      updated_at: nowIso,
      deleted_at: null,
    };
    await onSaveLog(entity);
    setMemoInput('');
  };

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    const nowIso = new Date().toISOString();
    const entity: BabyProfile = activeProfile
      ? {
          ...activeProfile,
          name: babyNameInput.trim() || '신유하',
          birth_date: birthDateInput,
          gender: genderInput,
          updated_at: nowIso,
        }
      : {
          id: crypto.randomUUID(),
          name: babyNameInput.trim() || '신유하',
          birth_date: birthDateInput,
          gender: genderInput,
          created_by: userId ?? 'local',
          created_at: nowIso,
          updated_at: nowIso,
          deleted_at: null,
        };
    await onSaveProfile(entity);
    setShowProfileEdit(false);
    setStatusMsg('아기 프로필을 저장했습니다.');
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="detail-modal share-modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h3>👶 육아 일지 (부부 실시간 공유)</h3>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="닫기">
            ✕
          </button>
        </div>

        <div className="detail-form">
          {/* 1. 아기 프로필 & D+일수 */}
          <div className="form-section share-card">
            <div className="inline-input" style={{ justifyContent: 'space-between' }}>
              <div>
                <strong>{ageLabel ?? '👧 신유하 (여아) 프로필을 저장해 주세요'}{activeProfile ? ` · ${activeProfile.gender === 'male' ? '남아' : '여아'}` : ''}</strong>
                {activeProfile && (
                  <div className="field-hint">출생일: {activeProfile.birth_date}</div>
                )}
              </div>
              <button type="button" onClick={() => setShowProfileEdit((s) => !s)}>
                {showProfileEdit ? '닫기' : activeProfile ? '수정' : '등록'}
              </button>
            </div>

            {showProfileEdit && (
              <form className="inline-input" onSubmit={(e) => void handleSaveProfile(e)}>
                <input
                  type="text"
                  value={babyNameInput}
                  onChange={(e) => setBabyNameInput(e.target.value)}
                  placeholder="아기 이름 / 태명"
                />
                <select
                  value={genderInput}
                  onChange={(e) => setGenderInput(e.target.value as 'female' | 'male')}
                >
                  <option value="female">👧 여자아이</option>
                  <option value="male">👦 남자아이</option>
                </select>
                <input
                  type="date"
                  value={birthDateInput}
                  onChange={(e) => setBirthDateInput(e.target.value)}
                />
                <button type="submit" className="primary-btn">
                  저장
                </button>
              </form>
            )}

            {activeProfile && (
              <button
                type="button"
                onClick={async () => {
                  const count = await onRegisterMilestones(
                    activeProfile.name,
                    activeProfile.birth_date
                  );
                  const total = buildBabyMilestonesAndVaccines(
                    activeProfile.name,
                    activeProfile.birth_date
                  ).length;
                  setStatusMsg(
                    count > 0
                      ? `기념일·예방접종 ${count}건을 달력에 등록했습니다.`
                      : `이미 ${total}건의 기념일·예방접종이 모두 등록되어 있습니다.`
                  );
                }}
              >
                💉 50·100·200일·첫돌·예방접종 달력 자동 등록
              </button>
            )}
          </div>

          {/* 2. 실시간 경과 배너 */}
          <div className="form-section share-card">
            <span className="field-label">⏱️ 실시간 상태</span>
            <div className="field-hint">
              {summary.latestFeed
                ? `🍼 마지막 수유/밥: ${formatElapsed(summary.latestFeed.started_at)} (${
                    summary.latestFeed.category === 'feed'
                      ? `${summary.latestFeed.amount_ml ?? ''}ml`
                      : summary.latestFeed.food_text ?? '식사'
                  } · ${summary.latestFeed.recorded_by_name || '부모'})`
                : '🍼 아직 수유/식사 기록이 없습니다.'}
            </div>
            {summary.activeSleep ? (
              <div className="inline-input" style={{ justifyContent: 'space-between' }}>
                <span className="field-label">
                  😴 현재 수면 중 ({formatElapsed(summary.activeSleep.started_at)})
                </span>
                <button
                  type="button"
                  className="primary-btn"
                  onClick={() =>
                    void onSaveLog({
                      ...summary.activeSleep!,
                      ended_at: new Date().toISOString(),
                      updated_at: new Date().toISOString(),
                    })
                  }
                >
                  ☀️ 깼어요
                </button>
              </div>
            ) : (
              <div className="field-hint">
                {summary.latestSleep
                  ? `😴 마지막 수면: ${formatElapsed(summary.latestSleep.ended_at ?? summary.latestSleep.started_at)}`
                  : '😴 아직 수면 기록이 없습니다.'}
              </div>
            )}
          </div>

          {/* 3. 1초 기록하기 */}
          <div className="form-section share-card">
            <span className="field-label">⚡ 1초 기록하기</span>
            <div className="inline-input">
              <input
                type="number"
                min={0}
                max={2000}
                value={feedMl}
                onChange={(e) => setFeedMl(e.target.value)}
                style={{ width: 90 }}
                placeholder="ml"
              />
              <button
                type="button"
                className="primary-btn"
                onClick={() =>
                  void createLog({
                    category: 'feed',
                    amount_ml: feedMl ? Number(feedMl) : null,
                    memo: memoInput,
                  })
                }
              >
                🍼 수유 기록
              </button>
              {!summary.activeSleep && (
                <button type="button" onClick={() => void createLog({ category: 'sleep' })}>
                  😴 잠듦
                </button>
              )}
              {(['pee', 'poop', 'both'] as DiaperKind[]).map((k) => (
                <button
                  key={k}
                  type="button"
                  onClick={() => void createLog({ category: 'diaper', diaper_kind: k })}
                >
                  {k === 'pee' ? '💧 소변' : k === 'poop' ? '💩 대변' : '💧💩 둘다'}
                </button>
              ))}
            </div>

            <div className="inline-input">
              <input
                type="text"
                value={foodInput}
                onChange={(e) => setFoodInput(e.target.value)}
                placeholder="먹은 음식 (예: 소고기 미음, 바나나)"
              />
              <button
                type="button"
                className="primary-btn"
                disabled={!foodInput.trim()}
                onClick={() => {
                  const v = foodInput.trim();
                  if (!v) return;
                  setFoodInput('');
                  void createLog({ category: 'food', food_text: v, memo: memoInput });
                }}
              >
                🥣 음식 기록
              </button>
            </div>

            <div className="inline-input">
              <input
                type="number"
                step="0.1"
                value={tempInput}
                onChange={(e) => setTempInput(e.target.value)}
                placeholder="체온(°C)"
                style={{ width: 100 }}
              />
              <input
                type="text"
                value={memoInput}
                onChange={(e) => setMemoInput(e.target.value)}
                placeholder="메모 / 투약 (예: 해열제)"
              />
              <button
                type="button"
                disabled={!tempInput.trim() && !memoInput.trim()}
                onClick={() => {
                  const t = tempInput.trim() ? Number(tempInput.trim()) : null;
                  const m = memoInput.trim();
                  setTempInput('');
                  void createLog({
                    category: t !== null ? 'temp' : 'medicine',
                    temperature: t,
                    memo: m,
                  });
                }}
              >
                🌡️ 체온/약
              </button>
            </div>
          </div>

          {/* 4. 날짜별 요약 & 타임라인 */}
          <div className="form-section share-card">
            <div className="inline-input" style={{ justifyContent: 'space-between' }}>
              <span className="field-label">📊 하루 요약</span>
              <input
                type="date"
                value={selectedDateKey}
                onChange={(e) => setSelectedDateKey(e.target.value)}
              />
            </div>
            <div className="field-hint">
              🍼 수유 {summary.feedCount}회 ({summary.totalFeedMl}ml) · 😴 수면{' '}
              {Math.floor(summary.totalSleepMinutes / 60)}시간 {summary.totalSleepMinutes % 60}분 · 💧{' '}
              {summary.peeCount} · 💩 {summary.poopCount}
            </div>
            {summary.foodItems.length > 0 && (
              <div className="field-hint">🥣 먹은 음식: {summary.foodItems.join(', ')}</div>
            )}

            <div className="member-list">
              {dayLogs.map((l) => (
                <div key={l.id} className="member-row">
                  <div className="member-info">
                    <span className="member-name">
                      {formatHm(l.started_at)} ·{' '}
                      {l.category === 'feed'
                        ? `🍼 수유 ${l.amount_ml ?? ''}ml`
                        : l.category === 'food'
                          ? `🥣 ${l.food_text ?? '음식'}`
                          : l.category === 'sleep'
                            ? l.ended_at
                              ? `😴 수면 (~${formatHm(l.ended_at)})`
                              : '😴 수면 중'
                            : l.category === 'diaper'
                              ? `🧷 기저귀 (${l.diaper_kind === 'pee' ? '소변' : l.diaper_kind === 'poop' ? '대변' : '둘다'})`
                              : l.category === 'temp'
                                ? `🌡️ ${l.temperature ?? ''}°C`
                                : '💊 투약'}
                    </span>
                    <span className="field-hint">
                      {l.recorded_by_name}
                      {l.memo ? ` · ${l.memo}` : ''}
                    </span>
                  </div>
                  <button
                    type="button"
                    className="danger-btn"
                    onClick={() =>
                      void onSaveLog({
                        ...l,
                        deleted_at: new Date().toISOString(),
                        updated_at: new Date().toISOString(),
                      })
                    }
                  >
                    삭제
                  </button>
                </div>
              ))}
            </div>
          </div>

          {statusMsg && <p className="field-hint">{statusMsg}</p>}
        </div>
      </div>
    </div>
  );
}
