export interface QuickParsedEvent {
  title: string;
  dateKey: string;
  isAllDay: boolean;
  startTime: string;
  endTime: string;
  colorOverride: string | null;
  reminderMinutes: number[];
}

const WEEKDAY_MAP: Record<string, number> = {
  일: 0,
  월: 1,
  화: 2,
  수: 3,
  목: 4,
  금: 5,
  토: 6,
};

function formatDateKeyLocal(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function addDaysLocal(base: Date, days: number): Date {
  return new Date(base.getFullYear(), base.getMonth(), base.getDate() + days);
}

function minutesToHhmm(totalMins: number): string {
  const wrapped = ((totalMins % 1440) + 1440) % 1440;
  const hh = String(Math.floor(wrapped / 60)).padStart(2, '0');
  const mm = String(wrapped % 60).padStart(2, '0');
  return `${hh}:${mm}`;
}

export function parseQuickEventInput(raw: string, now: Date = new Date()): QuickParsedEvent | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;

  let text = trimmed;
  let targetDate = new Date(now.getFullYear(), now.getMonth(), now.getDate());

  // 1. 날짜 토큰 파싱
  const relMatch = text.match(/(?:^|\s)(오늘|내일|모레)(?=\s|$)/);
  if (relMatch) {
    const token = relMatch[1];
    const offset = token === '내일' ? 1 : token === '모레' ? 2 : 0;
    targetDate = addDaysLocal(targetDate, offset);
    text = text.replace(relMatch[0], ' ');
  } else {
    const weekDayMatch = text.match(/(?:^|\s)(이번\s*주|다음\s*주)\s*([일월화수목금토])(?:요일)?(?=\s|$)/);
    if (weekDayMatch) {
      const isNextWeek = weekDayMatch[1].replace(/\s+/g, '') === '다음주';
      const targetDow = WEEKDAY_MAP[weekDayMatch[2]] ?? targetDate.getDay();
      const currentDow = targetDate.getDay();
      let delta = targetDow - currentDow;
      if (isNextWeek) {
        delta += 7;
      } else if (delta < 0) {
        delta += 7;
      }
      targetDate = addDaysLocal(targetDate, delta);
      text = text.replace(weekDayMatch[0], ' ');
    } else {
      const mdKoMatch = text.match(/(?:^|\s)(\d{1,2})\s*월\s*(\d{1,2})\s*일(?=\s|$)/);
      const mdSlashMatch = text.match(/(?:^|\s)(\d{1,2})[./-](\d{1,2})(?=\s|$)/);
      const match = mdKoMatch ?? mdSlashMatch;
      if (match) {
        const m = Number.parseInt(match[1], 10);
        const d = Number.parseInt(match[2], 10);
        if (m >= 1 && m <= 12 && d >= 1 && d <= 31) {
          let year = targetDate.getFullYear();
          const candidate = new Date(year, m - 1, d);
          if (candidate.getTime() < targetDate.getTime() - 180 * 86_400_000) {
            year += 1;
          }
          targetDate = new Date(year, m - 1, d);
          text = text.replace(match[0], ' ');
        }
      }
    }
  }

  // 2. 시각 토큰 파싱
  let isAllDay = true;
  let startTime = '09:00';
  let endTime = '10:00';

  const koTimeMatch = text.match(
    /(?:^|\s)(오전|오후|저녁|밤|낮)?\s*(\d{1,2})시(?:\s*(반|(\d{1,2})분))?(?=\s|$)/
  );
  const colonTimeMatch = text.match(/(?:^|\s)(\d{1,2}):(\d{2})(?=\s|$)/);

  if (koTimeMatch) {
    const period = koTimeMatch[1] ?? '';
    let hour = Number.parseInt(koTimeMatch[2], 10);
    const isHalf = koTimeMatch[3] === '반';
    const minute = isHalf ? 30 : koTimeMatch[4] ? Number.parseInt(koTimeMatch[4], 10) : 0;

    if ((period === '오후' || period === '저녁' || period === '밤' || period === '낮') && hour < 12) {
      hour += 12;
    } else if (period === '오전' && hour === 12) {
      hour = 0;
    }

    if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
      isAllDay = false;
      const startMins = hour * 60 + minute;
      startTime = minutesToHhmm(startMins);
      endTime = minutesToHhmm(Math.min(startMins + 60, 23 * 60 + 59));
      text = text.replace(koTimeMatch[0], ' ');
    }
  } else if (colonTimeMatch) {
    const hour = Number.parseInt(colonTimeMatch[1], 10);
    const minute = Number.parseInt(colonTimeMatch[2], 10);
    if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
      isAllDay = false;
      const startMins = hour * 60 + minute;
      startTime = minutesToHhmm(startMins);
      endTime = minutesToHhmm(Math.min(startMins + 60, 23 * 60 + 59));
      text = text.replace(colonTimeMatch[0], ' ');
    }
  }

  const cleanTitle = text.replace(/\s+/g, ' ').trim() || trimmed;

  // 3. 부동산/미팅 키워드 감지 시 기본 색상 및 알림 세팅
  let colorOverride: string | null = null;
  let reminderMinutes: number[] = [];
  if (/(계약|잔금)/.test(cleanTitle)) {
    colorOverride = '#EF4444';
    reminderMinutes = [1440, 60, 10];
  } else if (/임장/.test(cleanTitle)) {
    colorOverride = '#10B981';
    reminderMinutes = [60, 10];
  } else if (/(미팅|상담|방문|안내)/.test(cleanTitle)) {
    colorOverride = '#2563EB';
    reminderMinutes = [30, 10];
  }

  return {
    title: cleanTitle,
    dateKey: formatDateKeyLocal(targetDate),
    isAllDay,
    startTime,
    endTime,
    colorOverride,
    reminderMinutes,
  };
}
