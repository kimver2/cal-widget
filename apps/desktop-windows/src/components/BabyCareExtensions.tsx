import React, { useEffect, useMemo, useState } from 'react';
import {
  activeRecords,
  buildBabyTrendSeries,
  exportBabyLogsToCsv,
  extractBabyGrowthSeries,
  extractNewFoodChecklist,
  getWhoGrowthReference,
  type BabyLog,
  type BabyProfile,
} from '@cal-widget/shared';
import { compressImageFile } from '../lib/imageCompression.ts';
import { createAttachmentSignedUrl, uploadBabyPhoto } from '../lib/supabase.ts';

function downloadCsvFile(csvText: string, filename: string) {
  const blob = new Blob([csvText], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}

// ============================================================================
// ④ 주간/월간 추세 그래프 & 병원 제출용 CSV 내보내기
// ============================================================================

export function BabyTrendAndCsvSection({
  logs,
  selectedDateKey,
  babyName,
}: {
  logs: readonly BabyLog[];
  selectedDateKey: string;
  babyName: string;
}) {
  const [days, setDays] = useState<7 | 30>(7);
  const series = useMemo(
    () => buildBabyTrendSeries(logs, selectedDateKey, days),
    [logs, selectedDateKey, days]
  );

  const maxFeed = Math.max(800, ...series.map((d) => d.totalFeedMl));
  const maxSleep = Math.max(720, ...series.map((d) => d.totalSleepMinutes));
  const avgFeed = Math.round(series.reduce((s, d) => s + d.totalFeedMl, 0) / Math.max(1, series.length));
  const avgSleepH = (
    series.reduce((s, d) => s + d.totalSleepMinutes, 0) /
    Math.max(1, series.length) /
    60
  ).toFixed(1);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <section className="baby-card">
        <div className="baby-card-row">
          <div>
            <span className="field-label">수유·수면 추세 ({days}일)</span>
            <div className="field-hint tabular-num">
              일평균 수유 {avgFeed}ml · 수면 {avgSleepH}시간
            </div>
          </div>
          <div className="chip-row" style={{ margin: 0 }}>
            <button
              type="button"
              className={`chip-btn ${days === 7 ? 'active' : ''}`}
              onClick={() => setDays(7)}
            >
              7일
            </button>
            <button
              type="button"
              className={`chip-btn ${days === 30 ? 'active' : ''}`}
              onClick={() => setDays(30)}
            >
              30일
            </button>
          </div>
        </div>

        {/* SVG 막대(수유 ml) + 선(수면 h) 차트 */}
        <svg viewBox="0 0 360 130" style={{ width: '100%', height: 150, marginTop: 6 }}>
          {[0.25, 0.5, 0.75, 1].map((r) => (
            <line
              key={r}
              x1={8}
              x2={352}
              y1={105 - r * 90}
              y2={105 - r * 90}
              stroke="currentColor"
              strokeOpacity={0.1}
              strokeWidth={1}
            />
          ))}
          {series.map((d, idx) => {
            const slotW = 344 / series.length;
            const barW = Math.max(3, slotW * 0.55);
            const x = 8 + idx * slotW + (slotW - barW) / 2;
            const barH = (d.totalFeedMl / maxFeed) * 88;
            return (
              <g key={d.dateKey}>
                <rect
                  x={x}
                  y={105 - barH}
                  width={barW}
                  height={Math.max(1, barH)}
                  rx={2}
                  fill="#2563EB"
                  fillOpacity={0.78}
                >
                  <title>{`${d.dateKey}: 수유 ${d.totalFeedMl}ml / 수면 ${(d.totalSleepMinutes / 60).toFixed(1)}h`}</title>
                </rect>
                {(days === 7 || idx % 5 === 0 || idx === series.length - 1) && (
                  <text
                    x={x + barW / 2}
                    y={122}
                    fontSize={8}
                    textAnchor="middle"
                    fill="currentColor"
                    opacity={0.65}
                  >
                    {d.dateKey.slice(5)}
                  </text>
                )}
              </g>
            );
          })}
          <polyline
            fill="none"
            stroke="#6366F1"
            strokeWidth={2}
            points={series
              .map((d, idx) => {
                const slotW = 344 / series.length;
                const cx = 8 + idx * slotW + slotW / 2;
                const cy = 105 - (d.totalSleepMinutes / maxSleep) * 88;
                return `${cx.toFixed(1)},${cy.toFixed(1)}`;
              })
              .join(' ')}
          />
        </svg>
        <div className="field-hint" style={{ display: 'flex', gap: 12 }}>
          <span style={{ color: '#2563EB' }}>■ 수유량(ml)</span>
          <span style={{ color: '#6366F1' }}>━ 수면시간(h)</span>
        </div>
      </section>

      <section className="baby-card">
        <div className="baby-card-row">
          <div>
            <span className="field-label">병원 제출용 CSV 내보내기</span>
            <div className="field-hint">
              수유·이유식·수면·체온·성장·기저귀 전체 기록을 엑셀 호환 CSV로 저장합니다.
            </div>
          </div>
          <button
            type="button"
            className="primary-btn"
            onClick={() => {
              const csv = exportBabyLogsToCsv(logs, babyName);
              downloadCsvFile(csv, `육아기록_${babyName}_${selectedDateKey}.csv`);
            }}
          >
            CSV 다운로드
          </button>
        </div>
      </section>
    </div>
  );
}

// ============================================================================
// ③ 성장 기록 (키·몸무게·머리둘레) & WHO 성장 곡선
// ============================================================================

export function BabyGrowthSection({
  profile,
  logs,
  onSaveGrowth,
}: {
  profile: BabyProfile | null;
  logs: readonly BabyLog[];
  onSaveGrowth: (params: {
    weightKg: number | null;
    heightCm: number | null;
    headCm: number | null;
    memo: string;
  }) => Promise<void>;
}) {
  const [weightInput, setWeightInput] = useState('');
  const [heightInput, setHeightInput] = useState('');
  const [headInput, setHeadInput] = useState('');
  const [memoInput, setMemoInput] = useState('');
  const [saving, setSaving] = useState(false);

  const series = useMemo(
    () => extractBabyGrowthSeries(logs, profile?.birth_date),
    [logs, profile?.birth_date]
  );

  const gender = profile?.gender === 'male' ? 'male' : 'female';
  const latest = series[series.length - 1] ?? null;
  const whoLatest = getWhoGrowthReference(latest?.monthsOld ?? 9, gender);

  const weightPoints = series.filter((p) => p.weightKg != null);
  const maxW = Math.max(12, ...weightPoints.map((p) => p.weightKg ?? 0), whoLatest.weightKgP50 + 2);

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <section className="baby-card">
        <span className="field-label">성장 측정 기록</span>
        <div className="inline-input" style={{ flexWrap: 'wrap' }}>
          <input
            type="number"
            step="0.01"
            value={weightInput}
            onChange={(e) => setWeightInput(e.target.value)}
            placeholder="몸무게 (kg)"
            style={{ width: 100 }}
          />
          <input
            type="number"
            step="0.1"
            value={heightInput}
            onChange={(e) => setHeightInput(e.target.value)}
            placeholder="키 (cm)"
            style={{ width: 92 }}
          />
          <input
            type="number"
            step="0.1"
            value={headInput}
            onChange={(e) => setHeadInput(e.target.value)}
            placeholder="머리둘레 (cm)"
            style={{ width: 110 }}
          />
          <input
            type="text"
            value={memoInput}
            onChange={(e) => setMemoInput(e.target.value)}
            placeholder="메모 (영유아검진 등)"
            style={{ flex: 1, minWidth: 120 }}
          />
          <button
            type="button"
            className="primary-btn"
            disabled={saving || (!weightInput && !heightInput && !headInput)}
            onClick={async () => {
              setSaving(true);
              try {
                await onSaveGrowth({
                  weightKg: weightInput ? Number(weightInput) : null,
                  heightCm: heightInput ? Number(heightInput) : null,
                  headCm: headInput ? Number(headInput) : null,
                  memo: memoInput,
                });
                setWeightInput('');
                setHeightInput('');
                setHeadInput('');
                setMemoInput('');
              } finally {
                setSaving(false);
              }
            }}
          >
            {saving ? '저장 중...' : '성장 저장'}
          </button>
        </div>
        {latest && (
          <div className="field-hint tabular-num">
            최근 측정({latest.dateKey} · {latest.monthsOld}개월):{' '}
            {latest.weightKg != null ? `${latest.weightKg}kg` : '-'}{' '}
            / {latest.heightCm != null ? `${latest.heightCm}cm` : '-'}{' '}
            / 머리 {latest.headCm != null ? `${latest.headCm}cm` : '-'}{' '}
            (WHO 50% 기준: {whoLatest.weightKgP50}kg · {whoLatest.heightCmP50}cm)
          </div>
        )}
      </section>

      <section className="baby-card">
        <span className="field-label">체중 성장 곡선 (kg · WHO 50% 기준선 포함)</span>
        {weightPoints.length === 0 ? (
          <div className="field-hint">몸무게를 기록하면 WHO 기준선과 함께 성장 곡선이 표시됩니다.</div>
        ) : (
          <svg viewBox="0 0 360 130" style={{ width: '100%', height: 150, marginTop: 6 }}>
            <polyline
              fill="none"
              stroke="#94A3B8"
              strokeDasharray="4 3"
              strokeWidth={1.5}
              points={weightPoints
                .map((p, idx) => {
                  const x =
                    weightPoints.length === 1 ? 180 : 20 + (idx / (weightPoints.length - 1)) * 320;
                  const refW = getWhoGrowthReference(p.monthsOld, gender).weightKgP50;
                  const y = 108 - (refW / maxW) * 90;
                  return `${x.toFixed(1)},${y.toFixed(1)}`;
                })
                .join(' ')}
            />
            <polyline
              fill="none"
              stroke="#10B981"
              strokeWidth={2.5}
              points={weightPoints
                .map((p, idx) => {
                  const x =
                    weightPoints.length === 1 ? 180 : 20 + (idx / (weightPoints.length - 1)) * 320;
                  const y = 108 - ((p.weightKg ?? 0) / maxW) * 90;
                  return `${x.toFixed(1)},${y.toFixed(1)}`;
                })
                .join(' ')}
            />
            {weightPoints.map((p, idx) => {
              const x =
                weightPoints.length === 1 ? 180 : 20 + (idx / (weightPoints.length - 1)) * 320;
              const y = 108 - ((p.weightKg ?? 0) / maxW) * 90;
              return (
                <g key={p.id}>
                  <circle cx={x} cy={y} r={4} fill="#10B981" />
                  <text x={x} y={y - 7} fontSize={8} textAnchor="middle" fill="currentColor">
                    {p.weightKg}kg
                  </text>
                  <text x={x} y={123} fontSize={8} textAnchor="middle" fill="currentColor" opacity={0.65}>
                    {p.dateKey.slice(5)}
                  </text>
                </g>
              );
            })}
          </svg>
        )}
      </section>
    </div>
  );
}

// ============================================================================
// ⑤ 이유식 새 식재료 / 알레르기 반응 체크리스트
// ============================================================================

export function BabyFoodChecklistSection({ logs }: { logs: readonly BabyLog[] }) {
  const items = useMemo(() => extractNewFoodChecklist(logs), [logs]);

  const badgeLabel = (reaction: BabyLog['allergy_reaction']) => {
    if (reaction === 'severe') return { text: '주의 필요', color: '#DC2626' };
    if (reaction === 'mild') return { text: '경미 반응', color: '#D97706' };
    if (reaction === 'none') return { text: '이상 없음', color: '#059669' };
    return { text: '미체크', color: '#64748B' };
  };

  return (
    <section className="baby-card">
      <div className="baby-card-row">
        <span className="field-label">이유식 식재료 · 알레르기 체크리스트</span>
        <span className="field-hint tabular-num">총 {items.length}종</span>
      </div>
      {items.length === 0 ? (
        <div className="field-hint">
          이유식을 기록할 때 &quot;새 식재료&quot; 및 알레르기 반응을 선택하면 여기에 자동 누적됩니다.
        </div>
      ) : (
        <div className="baby-log-list">
          {items.map((item) => {
            const b = badgeLabel(item.latestReaction);
            return (
              <div key={item.foodName} className="baby-log-item">
                <div className="baby-log-main">
                  <strong>
                    {item.foodName} {item.isNewFood ? '🆕' : ''}
                  </strong>
                  <span className="field-hint tabular-num">
                    첫 시도 {item.firstTriedDateKey} · {item.tryCount}회
                  </span>
                </div>
                <span
                  style={{
                    fontSize: 11,
                    fontWeight: 600,
                    color: b.color,
                    padding: '2px 8px',
                    borderRadius: 999,
                    border: `1px solid ${b.color}`,
                  }}
                >
                  {b.text}
                </span>
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
}

// ============================================================================
// ⑥ 사진 일기 업로드 & 갤러리
// ============================================================================

export function BabyPhotoDiarySection({
  babyId,
  logs,
  onSavePhotoLog,
}: {
  babyId: string | null;
  logs: readonly BabyLog[];
  onSavePhotoLog: (storagePath: string, memo: string) => Promise<void>;
}) {
  const [memo, setMemo] = useState('');
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [urls, setUrls] = useState<Record<string, string>>({});
  const [previewUrl, setPreviewUrl] = useState<string | null>(null);

  const photoLogs = useMemo(
    () =>
      activeRecords(logs)
        .filter((l) => l.category === 'photo' && Boolean(l.photo_storage_path))
        .sort((a, b) => Date.parse(b.started_at) - Date.parse(a.started_at)),
    [logs]
  );

  useEffect(() => {
    let cancelled = false;
    (async () => {
      for (const log of photoLogs.slice(0, 24)) {
        const path = log.photo_storage_path;
        if (!path || urls[log.id]) continue;
        const signed = await createAttachmentSignedUrl(path, 3600);
        if (!cancelled && signed) {
          setUrls((prev) => ({ ...prev, [log.id]: signed }));
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [photoLogs, urls]);

  return (
    <section className="baby-card">
      <span className="field-label">아기 사진 일기</span>
      <div className="inline-input">
        <input
          type="text"
          value={memo}
          onChange={(e) => setMemo(e.target.value)}
          placeholder="오늘의 한 줄 일기"
        />
        <label className="primary-btn" style={{ cursor: uploading ? 'wait' : 'pointer', padding: '6px 12px' }}>
          {uploading ? '업로드 중...' : '사진 선택'}
          <input
            type="file"
            accept="image/*"
            disabled={uploading}
            style={{ display: 'none' }}
            onChange={async (e) => {
              const file = e.target.files?.[0];
              e.target.value = '';
              if (!file) return;
              setUploading(true);
              setError(null);
              try {
                const compressed = await compressImageFile(file);
                const path = await uploadBabyPhoto({
                  babyId,
                  blob: compressed.blob,
                  mimeType: compressed.mimeType,
                  extension: compressed.extension,
                });
                await onSavePhotoLog(path, memo.trim());
                setMemo('');
              } catch (err) {
                setError(err instanceof Error ? err.message : '사진 업로드 실패');
              } finally {
                setUploading(false);
              }
            }}
          />
        </label>
      </div>
      {error && <div className="field-hint" style={{ color: '#EF4444' }}>{error}</div>}

      {photoLogs.length === 0 ? (
        <div className="field-hint">아직 등록된 사진 일기가 없습니다.</div>
      ) : (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(3, minmax(0, 1fr))',
            gap: 8,
            marginTop: 8,
          }}
        >
          {photoLogs.map((log) => (
            <div
              key={log.id}
              style={{
                borderRadius: 8,
                overflow: 'hidden',
                border: '1px solid rgba(148,163,184,0.3)',
                cursor: urls[log.id] ? 'pointer' : 'default',
              }}
              onClick={() => urls[log.id] && setPreviewUrl(urls[log.id]!)}
            >
              {urls[log.id] ? (
                <img
                  src={urls[log.id]}
                  alt={log.memo || '아기 사진'}
                  style={{ width: '100%', height: 96, objectFit: 'cover', display: 'block' }}
                />
              ) : (
                <div style={{ height: 96, display: 'grid', placeItems: 'center', fontSize: 11 }}>
                  로딩...
                </div>
              )}
              <div style={{ padding: '4px 6px', fontSize: 11 }}>
                <div className="field-hint">{log.started_at.slice(0, 10)}</div>
                {log.memo && (
                  <div style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                    {log.memo}
                  </div>
                )}
              </div>
            </div>
          ))}
        </div>
      )}

      {previewUrl && (
        <div
          className="modal-backdrop"
          style={{ zIndex: 1200 }}
          onClick={() => setPreviewUrl(null)}
        >
          <img
            src={previewUrl}
            alt="확대 사진"
            style={{ maxWidth: '90vw', maxHeight: '85vh', borderRadius: 12 }}
          />
        </div>
      )}
    </section>
  );
}
