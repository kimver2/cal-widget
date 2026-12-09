export interface LunarDateInfo {
  month: number;
  day: number;
  isLeapMonth: boolean;
  label: string;
}

export interface HolidayInfo {
  dateKey: string;
  name: string;
  isLunar: boolean;
}

const SOLAR_FIXED_HOLIDAYS: Record<string, string> = {
  '01-01': '신정',
  '03-01': '삼일절',
  '05-05': '어린이날',
  '06-06': '현충일',
  '08-15': '광복절',
  '10-03': '개천절',
  '10-09': '한글날',
  '12-25': '성탄절',
};

let lunarFormatter: Intl.DateTimeFormat | null | undefined;

function getLunarFormatter(): Intl.DateTimeFormat | null {
  if (lunarFormatter !== undefined) return lunarFormatter;
  try {
    lunarFormatter = new Intl.DateTimeFormat('ko-KR-u-ca-chinese', {
      timeZone: 'Asia/Seoul',
      month: 'numeric',
      day: 'numeric',
    });
  } catch {
    lunarFormatter = null;
  }
  return lunarFormatter;
}

function addDaysToDateKey(dateKey: string, days: number): string {
  const [y, m, d] = dateKey.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + days));
  const yy = dt.getUTCFullYear();
  const mm = String(dt.getUTCMonth() + 1).padStart(2, '0');
  const dd = String(dt.getUTCDate()).padStart(2, '0');
  return `${yy}-${mm}-${dd}`;
}

/**
 * YYYY-MM-DD 양력 날짜 키를 한국 음력 정보로 변환합니다.
 * 내장 Intl Chinese(음력) 캘린더를 사용하며 미지원 환경에서는 null을 반환합니다.
 */
export function getLunarDate(dateKey: string): LunarDateInfo | null {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dateKey)) return null;
  const fmt = getLunarFormatter();
  if (!fmt) return null;

  try {
    const dt = new Date(`${dateKey}T12:00:00+09:00`);
    if (Number.isNaN(dt.getTime())) return null;

    const parts = fmt.formatToParts(dt);
    const rawMonth = parts.find((p) => p.type === 'month')?.value ?? '';
    const rawDay = parts.find((p) => p.type === 'day')?.value ?? '';

    const isLeapMonth = /윤|bis/i.test(rawMonth);
    const month = Number.parseInt(rawMonth.replace(/[^0-9]/g, ''), 10);
    const day = Number.parseInt(rawDay.replace(/[^0-9]/g, ''), 10);

    if (!Number.isFinite(month) || !Number.isFinite(day)) return null;

    return {
      month,
      day,
      isLeapMonth,
      label: `${isLeapMonth ? '윤' : ''}${month}.${day}`,
    };
  } catch {
    return null;
  }
}

/**
 * YYYY-MM-DD 날짜 키에 해당하는 대한민국 주요 양력·음력 공휴일을 반환합니다.
 */
export function getKoreanHoliday(dateKey: string): HolidayInfo | null {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dateKey)) return null;

  const solarName = SOLAR_FIXED_HOLIDAYS[dateKey.slice(5)] ?? null;
  let lunarName: string | null = null;

  const lunar = getLunarDate(dateKey);
  if (lunar && !lunar.isLeapMonth) {
    if (lunar.month === 1 && lunar.day === 1) {
      lunarName = '설날';
    } else if (lunar.month === 1 && lunar.day === 2) {
      lunarName = '설날 연휴';
    } else if (lunar.month === 4 && lunar.day === 8) {
      lunarName = '부처님오신날';
    } else if (lunar.month === 8 && lunar.day === 14) {
      lunarName = '추석 연휴';
    } else if (lunar.month === 8 && lunar.day === 15) {
      lunarName = '추석';
    } else if (lunar.month === 8 && lunar.day === 16) {
      lunarName = '추석 연휴';
    }
  }

  // 설날 전날은 음력 12월이 29일/30일 모두 가능하므로 다음 날이 음력 1.1인지로 판별합니다.
  if (!lunarName) {
    const nextLunar = getLunarDate(addDaysToDateKey(dateKey, 1));
    if (nextLunar && !nextLunar.isLeapMonth && nextLunar.month === 1 && nextLunar.day === 1) {
      lunarName = '설날 연휴';
    }
  }

  if (solarName && lunarName) {
    return {
      dateKey,
      name: `${solarName} · ${lunarName}`,
      isLunar: true,
    };
  }
  if (solarName) {
    return {
      dateKey,
      name: solarName,
      isLunar: false,
    };
  }
  if (lunarName) {
    return {
      dateKey,
      name: lunarName,
      isLunar: true,
    };
  }
  return null;
}
