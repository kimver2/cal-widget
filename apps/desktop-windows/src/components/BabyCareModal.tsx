import React, { useMemo, useState } from 'react';
import {
  activeRecords,
  buildBabyDayRhythm,
  buildBabyMilestonesAndVaccines,
  computeBabyNextPredictions,
  evaluateBabyMetricAgainstRange,
  formatBabyAgeLabel,
  getBabyAgeBenchmark,
  summarizeBabyLogsForDate,
  toLocalDateKey,
  type AllergyReaction,
  type BabyLog,
  type BabyProfile,
  type DiaperKind,
} from '@cal-widget/shared';
import type { BabyReminderSettings } from '../hooks/useBabyReminders.ts';
import {
  BabyFoodChecklistSection,
  BabyGrowthSection,
  BabyPhotoDiarySection,
  BabyTrendAndCsvSection,
} from './BabyCareExtensions.tsx';
import {
  IconBabyBottle,
  IconBabyBowl,
  IconBabyDiaper,
  IconBabyMoon,
} from './BabyIcons.tsx';
import { IconBaby, IconChevronLeft, IconChevronRight, IconX } from './Icons.tsx';

interface BabyCareModalProps {
  profiles: readonly BabyProfile[];
  logs: readonly BabyLog[];
  userId: string | null;
  authorName: string;
  initialDateKey?: string | null;
  reminderSettings: BabyReminderSettings;
  onUpdateReminderSettings: (patch: Partial<BabyReminderSettings>) => void;
  onSaveProfile: (profile: BabyProfile) => Promise<void> | void;
  onRegisterMilestones: (babyName: string, birthDate: string) => Promise<number>;
  onSaveLog: (log: BabyLog) => Promise<void> | void;
  onClose: () => void;
}

const FEED_PRESETS = [80, 120, 160, 200] as const;
const FOOD_PRESETS = ['소고기 미음', '쌀미음', '바나나', '간식'] as const;

const TIME_SLOTS_15M: string[] = Array.from({ length: 96 }, (_, idx) => {
  const totalMins = idx * 15;
  const hh = String(Math.floor(totalMins / 60)).padStart(2, '0');
  const mm = String(totalMins % 60).padStart(2, '0');
  return `${hh}:${mm}`;
});

function formatTimeLabelKo(hhmm: string): string {
  const [hStr, mStr] = hhmm.split(':');
  const h24 = Number.parseInt(hStr ?? '0', 10);
  const m = Number.parseInt(mStr ?? '0', 10);
  const period = h24 < 12 ? '오전' : '오후';
  const h12 = h24 % 12 === 0 ? 12 : h24 % 12;
  return `${period} ${h12}:${String(m).padStart(2, '0')}`;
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

function shiftDateKey(dateKey: string, days: number): string {
  const [y, m, d] = dateKey.split('-').map((n) => Number.parseInt(n, 10));
  if (!y || !m || !d) return dateKey;
  return toLocalDateKey(new Date(y, m - 1, d + days));
}

function getCategoryColor(category: BabyLog['category']): string {
  switch (category) {
    case 'feed':
      return '#2563EB';
    case 'food':
      return '#10B981';
    case 'sleep':
      return '#6366F1';
    case 'diaper':
      return '#F59E0B';
    case 'bath':
      return '#06B6D4';
    case 'growth':
      return '#14B8A6';
    case 'photo':
      return '#EC4899';
    case 'temp':
    case 'medicine':
    default:
      return '#EF4444';
  }
}

function formatLogTitle(log: BabyLog): string {
  switch (log.category) {
    case 'feed':
      return `수유 ${log.amount_ml ?? ''}ml`.trim();
    case 'food':
      return `${log.food_text ?? '이유식/음식'}${log.is_new_food ? ' 🆕' : ''}`;
    case 'sleep':
      return log.ended_at ? `수면 (~${formatHm(log.ended_at)})` : '수면 중';
    case 'diaper':
      return `기저귀 (${
        log.diaper_kind === 'pee'
          ? '소변'
          : log.diaper_kind === 'poop'
            ? '대변'
            : '소변·대변'
      })`;
    case 'temp':
      return `체온 ${log.temperature ?? ''}°C`;
    case 'bath':
      return '목욕';
    case 'growth': {
      const parts: string[] = [];
      if (log.weight_kg != null) parts.push(`${log.weight_kg}kg`);
      if (log.height_cm != null) parts.push(`${log.height_cm}cm`);
      if (log.head_cm != null) parts.push(`머리 ${log.head_cm}cm`);
      return `성장측정 ${parts.join(' · ')}`.trim();
    }
    case 'photo':
      return '사진 일기';
    case 'medicine':
    default:
      return '투약';
  }
}

export function BabyCareModal({
  profiles,
  logs,
  userId,
  authorName,
  initialDateKey,
  reminderSettings,
  onUpdateReminderSettings,
  onSaveProfile,
  onRegisterMilestones,
  onSaveLog,
  onClose,
}: BabyCareModalProps) {
  const activeProfile = activeRecords(profiles)[0] ?? null;
  const todayKey = toLocalDateKey(new Date());
  const [selectedDateKey, setSelectedDateKey] = useState(initialDateKey || todayKey);
  const [activeSection, setActiveSection] = useState<'today' | 'trend' | 'growth' | 'food' | 'photo'>('today');

  const [babyNameInput, setBabyNameInput] = useState(activeProfile?.name ?? '신유하');
  const [birthDateInput, setBirthDateInput] = useState(
    activeProfile?.birth_date ?? '2026-02-11'
  );
  const [genderInput, setGenderInput] = useState<'female' | 'male'>(
    activeProfile?.gender === 'male' ? 'male' : 'female'
  );
  const [showProfileEdit, setShowProfileEdit] = useState(!activeProfile);

  const [useCurrentTime, setUseCurrentTime] = useState(true);
  const [customTimeHhmm, setCustomTimeHhmm] = useState(() => {
    const d = new Date();
    const rounded = Math.floor(d.getMinutes() / 15) * 15;
    return `${String(d.getHours()).padStart(2, '0')}:${String(rounded).padStart(2, '0')}`;
  });

  const [feedMl, setFeedMl] = useState('120');
  const [foodInput, setFoodInput] = useState('');
  const [isNewFood, setIsNewFood] = useState(false);
  const [allergyReaction, setAllergyReaction] = useState<AllergyReaction>('none');
  const [tempInput, setTempInput] = useState('');
  const [memoInput, setMemoInput] = useState('');
  const [statusMsg, setStatusMsg] = useState<string | null>(null);

  const predictions = useMemo(
    () =>
      computeBabyNextPredictions(
        logs,
        activeProfile?.birth_date ?? '2026-02-11',
        Date.now(),
        reminderSettings.feedIntervalMins,
        reminderSettings.wakeWindowMins
      ),
    [logs, activeProfile?.birth_date, reminderSettings.feedIntervalMins, reminderSettings.wakeWindowMins]
  );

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

  const rhythm = useMemo(
    () => buildBabyDayRhythm(logs, selectedDateKey),
    [logs, selectedDateKey]
  );

  const benchmark = useMemo(
    () => getBabyAgeBenchmark(activeProfile?.birth_date ?? '2026-02-11', selectedDateKey),
    [activeProfile?.birth_date, selectedDateKey]
  );

  const feedEval = useMemo(
    () =>
      evaluateBabyMetricAgainstRange(
        summary.totalFeedMl,
        benchmark.feedMinMl,
        benchmark.feedMaxMl
      ),
    [summary.totalFeedMl, benchmark.feedMinMl, benchmark.feedMaxMl]
  );

  const sleepEval = useMemo(
    () =>
      evaluateBabyMetricAgainstRange(
        summary.totalSleepMinutes,
        benchmark.sleepMinMinutes,
        benchmark.sleepMaxMinutes
      ),
    [summary.totalSleepMinutes, benchmark.sleepMinMinutes, benchmark.sleepMaxMinutes]
  );

  const formatHoursRange = (minMins: number, maxMins: number): string => {
    const fmt = (m: number) => (m / 60).toFixed(1).replace(/\.0$/, '');
    return `${fmt(minMins)}~${fmt(maxMins)}시간`;
  };

  const formatSleepTotal = (mins: number): string => {
    const h = Math.floor(mins / 60);
    const m = mins % 60;
    return h > 0 ? `${h}시간 ${m}분` : `${m}분`;
  };

  const resolveRecordIso = (): string => {
    if (useCurrentTime) return new Date().toISOString();
    const parsed = new Date(`${selectedDateKey}T${customTimeHhmm}:00`);
    return Number.isNaN(parsed.getTime()) ? new Date().toISOString() : parsed.toISOString();
  };

  const createLog = async (patch: Partial<BabyLog> & { category: BabyLog['category'] }) => {
    const nowIso = new Date().toISOString();
    const startedAt = patch.started_at ?? resolveRecordIso();
    const entity: BabyLog = {
      id: crypto.randomUUID(),
      baby_id: activeProfile?.id ?? null,
      category: patch.category,
      started_at: startedAt,
      ended_at: patch.ended_at ?? null,
      amount_ml: patch.amount_ml ?? null,
      temperature: patch.temperature ?? null,
      food_text: patch.food_text ?? null,
      diaper_kind: patch.diaper_kind ?? null,
      weight_kg: patch.weight_kg ?? null,
      height_cm: patch.height_cm ?? null,
      head_cm: patch.head_cm ?? null,
      is_new_food: patch.is_new_food ?? false,
      allergy_reaction: patch.allergy_reaction ?? null,
      photo_storage_path: patch.photo_storage_path ?? null,
      memo: patch.memo ?? '',
      recorded_by: userId ?? 'local',
      recorded_by_name: authorName || '부모',
      created_at: nowIso,
      updated_at: nowIso,
      deleted_at: null,
    };
    await onSaveLog(entity);
    setMemoInput('');
    setStatusMsg(`${formatLogTitle(entity)} 기록을 저장했습니다.`);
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
    <div className="modal-backdrop">
      <div className="detail-modal baby-modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <div className="baby-modal-title">
            <IconBaby size={18} />
            <h3>육아 일지 · 부부 실시간 공유</h3>
          </div>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="닫기">
            <IconX size={16} />
          </button>
        </div>

        <div className="baby-grid">
          {/* 좌측: 프로필 + 실시간 상태 + 빠른 기록 */}
          <div className="baby-col">
            <section className="baby-card">
              <div className="baby-card-row">
                <div>
                  <div className="baby-profile-title">
                    {ageLabel ?? '신유하 (여) 프로필을 등록해 주세요'}
                    {activeProfile
                      ? ` (${activeProfile.gender === 'male' ? '남' : '여'})`
                      : ''}
                  </div>
                  {activeProfile && (
                    <div className="field-hint tabular-num">출생일 {activeProfile.birth_date}</div>
                  )}
                </div>
                <button type="button" onClick={() => setShowProfileEdit((s) => !s)}>
                  {showProfileEdit ? '닫기' : activeProfile ? '수정' : '등록'}
                </button>
              </div>

              {showProfileEdit && (
                <form className="baby-profile-form" onSubmit={(e) => void handleSaveProfile(e)}>
                  <input
                    type="text"
                    value={babyNameInput}
                    onChange={(e) => setBabyNameInput(e.target.value)}
                    placeholder="아기 이름"
                  />
                  <select
                    value={genderInput}
                    onChange={(e) => setGenderInput(e.target.value as 'female' | 'male')}
                  >
                    <option value="female">여아</option>
                    <option value="male">남아</option>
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
                  50·100·200일·첫돌·예방접종 달력 자동 등록
                </button>
              )}
            </section>

            <section className="baby-card baby-status-card">
              <span className="field-label">실시간 경과</span>
              <div className="baby-status-line tabular-num">
                {summary.latestFeed
                  ? `마지막 수유/밥: ${formatElapsed(summary.latestFeed.started_at)} (${
                      summary.latestFeed.category === 'feed'
                        ? `${summary.latestFeed.amount_ml ?? ''}ml`
                        : summary.latestFeed.food_text ?? '식사'
                    } · ${summary.latestFeed.recorded_by_name || '부모'})`
                  : '아직 수유/식사 기록이 없습니다.'}
              </div>
              {summary.activeSleep ? (
                <div className="baby-card-row">
                  <span className="baby-sleep-active tabular-num">
                    현재 수면 중 ({formatElapsed(summary.activeSleep.started_at)})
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
                    깼어요
                  </button>
                </div>
              ) : (
                <div className="field-hint tabular-num">
                  {summary.latestSleep
                    ? `마지막 수면: ${formatElapsed(summary.latestSleep.ended_at ?? summary.latestSleep.started_at)}`
                    : '아직 수면 기록이 없습니다.'}
                </div>
              )}

              {/* ① 다음 수유·낮잠 예상 시각 & ② 로컬 알림 설정 */}
              <div
                style={{
                  marginTop: 8,
                  paddingTop: 8,
                  borderTop: '1px solid rgba(148, 163, 184, 0.25)',
                  display: 'flex',
                  flexDirection: 'column',
                  gap: 6,
                }}
              >
                <div className="field-hint tabular-num" style={{ fontWeight: 600 }}>
                  {predictions.nextFeedAt
                    ? `🍼 다음 수유 예상: ${formatHm(predictions.nextFeedAt)} (${
                        predictions.isFeedOverdue
                          ? `${Math.abs(predictions.feedRemainingMins ?? 0)}분 경과`
                          : `${predictions.feedRemainingMins ?? 0}분 후`
                      })`
                    : '🍼 수유 기록 후 다음 예상 시각이 계산됩니다.'}
                </div>
                <div className="field-hint tabular-num" style={{ fontWeight: 600 }}>
                  {predictions.isSleeping
                    ? '😴 현재 수면 중 (기상 후 낮잠 예상 시각 계산)'
                    : predictions.nextNapAt
                      ? `😴 다음 낮잠 예상: ${formatHm(predictions.nextNapAt)} (${
                          predictions.isNapOverdue
                            ? `${Math.abs(predictions.napRemainingMins ?? 0)}분 경과`
                            : `${predictions.napRemainingMins ?? 0}분 후`
                        } · 깨시 ${predictions.wakeWindowMinMins}~${predictions.wakeWindowMaxMins}분)`
                      : '😴 수면 기록 후 낮잠 예상 시각이 계산됩니다.'}
                </div>
                <div className="chip-row" style={{ marginTop: 2, alignItems: 'center' }}>
                  <label className="checkbox-inline" style={{ fontSize: 11 }}>
                    <input
                      type="checkbox"
                      checked={reminderSettings.feedEnabled}
                      onChange={(e) => onUpdateReminderSettings({ feedEnabled: e.target.checked })}
                    />
                    수유 알림
                  </label>
                  <select
                    className="time-select"
                    value={reminderSettings.feedIntervalMins}
                    onChange={(e) =>
                      onUpdateReminderSettings({ feedIntervalMins: Number(e.target.value) })
                    }
                    style={{ fontSize: 11 }}
                  >
                    <option value={150}>2.5시간</option>
                    <option value={180}>3시간</option>
                    <option value={210}>3.5시간</option>
                    <option value={240}>4시간</option>
                  </select>
                  <label className="checkbox-inline" style={{ fontSize: 11 }}>
                    <input
                      type="checkbox"
                      checked={reminderSettings.napEnabled}
                      onChange={(e) => onUpdateReminderSettings({ napEnabled: e.target.checked })}
                    />
                    낮잠 알림
                  </label>
                </div>
              </div>
            </section>

            <section className="baby-card">
              <div className="baby-card-row">
                <span className="field-label">빠른 기록</span>
                <div className="baby-time-toggle">
                  <label className="checkbox-inline">
                    <input
                      type="checkbox"
                      checked={useCurrentTime}
                      onChange={(e) => setUseCurrentTime(e.target.checked)}
                    />
                    지금 시각
                  </label>
                  {!useCurrentTime && (
                    <select
                      className="time-select"
                      value={customTimeHhmm}
                      onChange={(e) => setCustomTimeHhmm(e.target.value)}
                    >
                      {TIME_SLOTS_15M.map((slot) => (
                        <option key={slot} value={slot}>
                          {formatTimeLabelKo(slot)}
                        </option>
                      ))}
                    </select>
                  )}
                </div>
              </div>

              <div className="chip-row">
                {FEED_PRESETS.map((ml) => (
                  <button
                    key={ml}
                    type="button"
                    className={`chip-btn ${feedMl === String(ml) ? 'active' : ''}`}
                    onClick={() => setFeedMl(String(ml))}
                  >
                    {ml}ml
                  </button>
                ))}
              </div>
              <div className="inline-input">
                <input
                  type="number"
                  min={0}
                  max={2000}
                  value={feedMl}
                  onChange={(e) => setFeedMl(e.target.value)}
                  style={{ width: 88 }}
                  placeholder="ml"
                />
                <button
                  type="button"
                  className="primary-btn"
                  style={{ flex: 1 }}
                  onClick={() =>
                    void createLog({
                      category: 'feed',
                      amount_ml: feedMl ? Number(feedMl) : null,
                      memo: memoInput,
                    })
                  }
                >
                  수유 기록
                </button>
              </div>

              <div className="baby-quick-grid">
                {!summary.activeSleep && (
                  <button type="button" onClick={() => void createLog({ category: 'sleep' })}>
                    잠듦
                  </button>
                )}
                {(['pee', 'poop', 'both'] as DiaperKind[]).map((k) => (
                  <button
                    key={k}
                    type="button"
                    onClick={() => void createLog({ category: 'diaper', diaper_kind: k })}
                  >
                    {k === 'pee' ? '소변' : k === 'poop' ? '대변' : '둘다'}
                  </button>
                ))}
                <button
                  type="button"
                  onClick={() => void createLog({ category: 'bath', memo: memoInput })}
                >
                  🛁 목욕
                </button>
              </div>

              <div className="chip-row" style={{ marginTop: 6 }}>
                {(['해열제', '처방약', '비타민D'] as const).map((med) => (
                  <button
                    key={med}
                    type="button"
                    className="chip-btn"
                    onClick={() => void createLog({ category: 'medicine', memo: med })}
                  >
                    💊 {med}
                  </button>
                ))}
              </div>

              <div className="chip-row">
                {FOOD_PRESETS.map((preset) => (
                  <button
                    key={preset}
                    type="button"
                    className="chip-btn"
                    onClick={() =>
                      void createLog({
                        category: 'food',
                        food_text: preset,
                        is_new_food: isNewFood,
                        allergy_reaction: allergyReaction,
                        memo: memoInput,
                      })
                    }
                  >
                    {preset}
                  </button>
                ))}
              </div>
              <div className="inline-input">
                <input
                  type="text"
                  value={foodInput}
                  onChange={(e) => setFoodInput(e.target.value)}
                  placeholder="음식 직접 입력"
                />
                <button
                  type="button"
                  className="primary-btn"
                  disabled={!foodInput.trim()}
                  onClick={() => {
                    const v = foodInput.trim();
                    if (!v) return;
                    setFoodInput('');
                    void createLog({
                      category: 'food',
                      food_text: v,
                      is_new_food: isNewFood,
                      allergy_reaction: allergyReaction,
                      memo: memoInput,
                    });
                    setIsNewFood(false);
                  }}
                >
                  음식 기록
                </button>
              </div>
              <div className="chip-row" style={{ marginTop: 4, alignItems: 'center' }}>
                <label className="checkbox-inline" style={{ fontSize: 11 }}>
                  <input
                    type="checkbox"
                    checked={isNewFood}
                    onChange={(e) => setIsNewFood(e.target.checked)}
                  />
                  새 식재료
                </label>
                <select
                  className="time-select"
                  value={allergyReaction}
                  onChange={(e) => setAllergyReaction(e.target.value as AllergyReaction)}
                  style={{ fontSize: 11 }}
                >
                  <option value="none">알레르기 이상없음</option>
                  <option value="mild">경미 반응</option>
                  <option value="severe">주의 필요</option>
                </select>
              </div>

              <div className="inline-input">
                <input
                  type="number"
                  step="0.1"
                  value={tempInput}
                  onChange={(e) => setTempInput(e.target.value)}
                  placeholder="체온(°C)"
                  style={{ width: 92 }}
                />
                <input
                  type="text"
                  value={memoInput}
                  onChange={(e) => setMemoInput(e.target.value)}
                  placeholder="메모 / 투약"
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
                  기록
                </button>
              </div>
            </section>
          </div>

          {/* 우측: 섹션 탭 + 하루 요약 / 추세 / 성장 / 식재료 / 사진 일기 */}
          <div className="baby-col">
            <div className="chip-row" style={{ marginBottom: 4 }}>
              {(
                [
                  ['today', '오늘'],
                  ['trend', '추세·CSV'],
                  ['growth', '성장 곡선'],
                  ['food', '식재료·알레르기'],
                  ['photo', '사진 일기'],
                ] as const
              ).map(([key, label]) => (
                <button
                  key={key}
                  type="button"
                  className={`chip-btn ${activeSection === key ? 'active' : ''}`}
                  onClick={() => setActiveSection(key)}
                >
                  {label}
                </button>
              ))}
            </div>

            {activeSection === 'trend' && (
              <BabyTrendAndCsvSection
                logs={logs}
                selectedDateKey={selectedDateKey}
                babyName={activeProfile?.name ?? '신유하'}
              />
            )}

            {activeSection === 'growth' && (
              <BabyGrowthSection
                profile={activeProfile}
                logs={logs}
                onSaveGrowth={async ({ weightKg, heightCm, headCm, memo }) => {
                  await createLog({
                    category: 'growth',
                    weight_kg: weightKg,
                    height_cm: heightCm,
                    head_cm: headCm,
                    memo,
                  });
                }}
              />
            )}

            {activeSection === 'food' && <BabyFoodChecklistSection logs={logs} />}

            {activeSection === 'photo' && (
              <BabyPhotoDiarySection
                babyId={activeProfile?.id ?? null}
                logs={logs}
                onSavePhotoLog={async (storagePath, memo) => {
                  await createLog({
                    category: 'photo',
                    photo_storage_path: storagePath,
                    memo,
                  });
                }}
              />
            )}

            {activeSection === 'today' && (
              <>
            <section className="baby-card">
              <div className="baby-card-row">
                <button
                  type="button"
                  onClick={() => setSelectedDateKey(shiftDateKey(selectedDateKey, -1))}
                  aria-label="이전 날짜"
                >
                  <IconChevronLeft size={14} />
                  <span>어제</span>
                </button>
                <input
                  type="date"
                  value={selectedDateKey}
                  onChange={(e) => setSelectedDateKey(e.target.value)}
                  style={{ width: 140 }}
                />
                <button
                  type="button"
                  onClick={() => setSelectedDateKey(shiftDateKey(selectedDateKey, 1))}
                  aria-label="다음 날짜"
                >
                  <span>내일</span>
                  <IconChevronRight size={14} />
                </button>
              </div>

              <div className="baby-stat-grid">
                <div className="baby-stat-box baby-stat-feed">
                  <span className="baby-stat-icon-badge baby-badge-feed">
                    <IconBabyBottle size={18} />
                  </span>
                  <span className="field-label">수유</span>
                  <strong className="tabular-num">{summary.totalFeedMl}ml</strong>
                  <span className="field-hint tabular-num">{summary.feedCount}회</span>
                </div>
                <div className="baby-stat-box baby-stat-sleep">
                  <span className="baby-stat-icon-badge baby-badge-sleep">
                    <IconBabyMoon size={18} />
                  </span>
                  <span className="field-label">수면</span>
                  <strong className="tabular-num">
                    {Math.floor(summary.totalSleepMinutes / 60)}h {summary.totalSleepMinutes % 60}m
                  </strong>
                  <span className="field-hint">누적</span>
                </div>
                <div className="baby-stat-box baby-stat-diaper">
                  <span className="baby-stat-icon-badge baby-badge-diaper">
                    <IconBabyDiaper size={18} />
                  </span>
                  <span className="field-label">기저귀</span>
                  <strong className="tabular-num">
                    {summary.peeCount + summary.poopCount}회
                  </strong>
                  <span className="field-hint tabular-num">
                    소{summary.peeCount} · 대{summary.poopCount}
                  </span>
                </div>
                <div className="baby-stat-box baby-stat-food">
                  <span className="baby-stat-icon-badge baby-badge-food">
                    <IconBabyBowl size={18} />
                  </span>
                  <span className="field-label">이유식</span>
                  <strong className="tabular-num">{summary.foodItems.length}회</strong>
                  <span className="field-hint baby-food-preview">
                    {summary.foodItems.length > 0 ? summary.foodItems[0] : '기록 없음'}
                  </span>
                </div>
              </div>

              {summary.foodItems.length > 0 && (
                <div className="baby-food-chips">
                  {summary.foodItems.map((item, idx) => (
                    <span key={`${item}-${idx}`} className="baby-food-chip">
                      {item}
                    </span>
                  ))}
                </div>
              )}

              {/* 24시간 하루 리듬 차트 */}
              <div className="baby-rhythm-box">
                <div className="baby-card-row">
                  <span className="field-label">24시간 하루 리듬</span>
                  <div className="baby-rhythm-legend">
                    <span>
                      <i className="dot-feed" />
                      수유
                    </span>
                    <span>
                      <i className="dot-sleep" />
                      수면
                    </span>
                    <span>
                      <i className="dot-food" />
                      이유식
                    </span>
                    <span>
                      <i className="dot-diaper" />
                      기저귀
                    </span>
                  </div>
                </div>
                <div className="baby-rhythm-track" role="img" aria-label="24시간 아기 하루 리듬">
                  <div className="baby-rhythm-night" style={{ left: '0%', width: '25%' }} />
                  <div className="baby-rhythm-night" style={{ left: '83.33%', width: '16.67%' }} />
                  {rhythm.sleepSpans.map((span) => {
                    const leftPct = (span.startMinute / 1440) * 100;
                    const widthPct = Math.max(1.2, ((span.endMinute - span.startMinute) / 1440) * 100);
                    return (
                      <div
                        key={span.id}
                        className={`baby-rhythm-sleep ${span.isOngoing ? 'ongoing' : ''}`}
                        style={{ left: `${leftPct}%`, width: `${widthPct}%` }}
                        title={span.label}
                      />
                    );
                  })}
                  {rhythm.points.map((pt) => {
                    const leftPct = Math.min(98.5, Math.max(1.5, (pt.minute / 1440) * 100));
                    return (
                      <span
                        key={pt.id}
                        className={`baby-rhythm-dot cat-${pt.category}`}
                        style={{ left: `${leftPct}%` }}
                        title={pt.label}
                      />
                    );
                  })}
                  {rhythm.sleepSpans.length === 0 && rhythm.points.length === 0 && (
                    <span className="baby-rhythm-empty">기록이 쌓이면 하루 리듬이 그려져요</span>
                  )}
                </div>
                <div className="baby-rhythm-axis tabular-num">
                  <span>0시</span>
                  <span>6시</span>
                  <span>12시</span>
                  <span>18시</span>
                  <span>24시</span>
                </div>
              </div>

              {/* 월령별 평균 비교 그래프 */}
              <div className="baby-benchmark-box">
                <div className="baby-card-row">
                  <span className="field-label">또래 평균과 비교</span>
                  <span className="baby-age-badge tabular-num">
                    {activeProfile ? benchmark.bracketLabel : '참고 평균'}
                  </span>
                </div>

                <div className="baby-bench-item">
                  <div className="baby-bench-header">
                    <span className="baby-bench-title">
                      <IconBabyBottle size={15} />
                      <span>하루 수유량</span>
                      <span className="field-hint tabular-num">
                        (평균 {benchmark.feedMinMl}~{benchmark.feedMaxMl}ml)
                      </span>
                    </span>
                    <span className="baby-bench-right">
                      <strong className="tabular-num">{summary.totalFeedMl}ml</strong>
                      <span className={`baby-bench-pill status-${feedEval.status}`}>
                        {feedEval.statusLabel}
                      </span>
                    </span>
                  </div>
                  <div className="baby-bench-track">
                    <div
                      className="baby-bench-range"
                      style={{
                        left: `${feedEval.minRatio * 100}%`,
                        width: `${(feedEval.maxRatio - feedEval.minRatio) * 100}%`,
                      }}
                    />
                    <div
                      className="baby-bench-mid"
                      style={{ left: `${feedEval.midRatio * 100}%` }}
                    />
                    <div
                      className="baby-bench-fill fill-feed"
                      style={{ width: `${feedEval.valueRatio * 100}%` }}
                    />
                  </div>
                </div>

                <div className="baby-bench-item">
                  <div className="baby-bench-header">
                    <span className="baby-bench-title">
                      <IconBabyMoon size={15} />
                      <span>하루 수면</span>
                      <span className="field-hint tabular-num">
                        (평균 {formatHoursRange(benchmark.sleepMinMinutes, benchmark.sleepMaxMinutes)})
                      </span>
                    </span>
                    <span className="baby-bench-right">
                      <strong className="tabular-num">
                        {formatSleepTotal(summary.totalSleepMinutes)}
                      </strong>
                      <span className={`baby-bench-pill status-${sleepEval.status}`}>
                        {sleepEval.statusLabel}
                      </span>
                    </span>
                  </div>
                  <div className="baby-bench-track">
                    <div
                      className="baby-bench-range"
                      style={{
                        left: `${sleepEval.minRatio * 100}%`,
                        width: `${(sleepEval.maxRatio - sleepEval.minRatio) * 100}%`,
                      }}
                    />
                    <div
                      className="baby-bench-mid"
                      style={{ left: `${sleepEval.midRatio * 100}%` }}
                    />
                    <div
                      className="baby-bench-fill fill-sleep"
                      style={{ width: `${sleepEval.valueRatio * 100}%` }}
                    />
                  </div>
                </div>

                <div className="baby-bench-note">
                  ※ 일반적인 월령별 참고 평균이며 아이마다 차이가 있어요.
                </div>
              </div>
            </section>

            <section className="baby-card baby-timeline-card">
              <div className="baby-card-row">
                <span className="field-label">기록 타임라인</span>
                <span className="field-hint tabular-num">{dayLogs.length}건</span>
              </div>
              <div className="baby-log-list">
                {dayLogs.length === 0 ? (
                  <div className="baby-empty-hint">이 날짜에 기록된 일지가 없습니다.</div>
                ) : (
                  dayLogs.map((l) => (
                    <div key={l.id} className="baby-log-item">
                      <span
                        className="baby-log-bar"
                        style={{ backgroundColor: getCategoryColor(l.category) }}
                      />
                      <span className="baby-log-time tabular-num">{formatHm(l.started_at)}</span>
                      <div className="baby-log-body">
                        <div className="baby-log-title">{formatLogTitle(l)}</div>
                        <div className="field-hint">
                          {l.recorded_by_name}
                          {l.memo ? ` · ${l.memo}` : ''}
                        </div>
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
                  ))
                )}
              </div>
            </section>
              </>
            )}
          </div>
        </div>

        {statusMsg && <p className="field-hint">{statusMsg}</p>}
      </div>
    </div>
  );
}
