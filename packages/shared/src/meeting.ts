export interface MeetingClientMeta {
  clientName: string;
  clientPhone: string;
  propertyInfo: string;
}

export interface MeetingPreset {
  id: 'client_meeting' | 'site_visit' | 'contract' | 'phone_consult';
  label: string;
  titlePrefix: string;
  durationMinutes: number;
  color: string;
  reminderMinutes: number[];
}

export const MEETING_PRESETS: readonly MeetingPreset[] = [
  {
    id: 'client_meeting',
    label: '고객 미팅',
    titlePrefix: '[고객미팅] ',
    durationMinutes: 60,
    color: '#2563EB',
    reminderMinutes: [30, 10],
  },
  {
    id: 'site_visit',
    label: '현장 임장',
    titlePrefix: '[임장] ',
    durationMinutes: 90,
    color: '#10B981',
    reminderMinutes: [60, 10],
  },
  {
    id: 'contract',
    label: '계약·잔금',
    titlePrefix: '[계약] ',
    durationMinutes: 60,
    color: '#EF4444',
    reminderMinutes: [1440, 60, 10],
  },
  {
    id: 'phone_consult',
    label: '전화 상담',
    titlePrefix: '[상담] ',
    durationMinutes: 30,
    color: '#F59E0B',
    reminderMinutes: [10],
  },
];

const CLIENT_PREFIX = '[고객] ';
const PHONE_PREFIX = '[연락처] ';
const PROPERTY_PREFIX = '[매물] ';

export function parseMeetingDescription(raw: string): {
  meta: MeetingClientMeta;
  body: string;
} {
  const meta: MeetingClientMeta = {
    clientName: '',
    clientPhone: '',
    propertyInfo: '',
  };
  if (!raw) return { meta, body: '' };

  const lines = raw.replace(/\r\n/g, '\n').split('\n');
  let idx = 0;
  let foundAnyMeta = false;

  while (idx < lines.length) {
    const line = lines[idx].trim();
    if (line.startsWith(CLIENT_PREFIX)) {
      meta.clientName = line.slice(CLIENT_PREFIX.length).trim();
      foundAnyMeta = true;
      idx += 1;
      continue;
    }
    if (line.startsWith(PHONE_PREFIX)) {
      meta.clientPhone = line.slice(PHONE_PREFIX.length).trim();
      foundAnyMeta = true;
      idx += 1;
      continue;
    }
    if (line.startsWith(PROPERTY_PREFIX)) {
      meta.propertyInfo = line.slice(PROPERTY_PREFIX.length).trim();
      foundAnyMeta = true;
      idx += 1;
      continue;
    }
    break;
  }

  if (!foundAnyMeta) {
    return { meta, body: raw };
  }

  if (idx < lines.length && lines[idx].trim() === '---') {
    idx += 1;
  }
  const body = lines.slice(idx).join('\n').trimStart();
  return { meta, body };
}

export function serializeMeetingDescription(meta: MeetingClientMeta, body: string): string {
  const client = meta.clientName.trim();
  const phone = meta.clientPhone.trim();
  const property = meta.propertyInfo.trim();
  const cleanBody = body.trim();

  const headerLines: string[] = [];
  if (client) headerLines.push(`${CLIENT_PREFIX}${client}`);
  if (phone) headerLines.push(`${PHONE_PREFIX}${phone}`);
  if (property) headerLines.push(`${PROPERTY_PREFIX}${property}`);

  if (headerLines.length === 0) {
    return cleanBody;
  }
  if (!cleanBody) {
    return headerLines.join('\n');
  }
  return `${headerLines.join('\n')}\n---\n${cleanBody}`;
}
