import React from 'react';

interface BabyIconProps {
  size?: number;
}

/** 젖병 (스카이 블루) */
export function IconBabyBottle({ size = 20 }: BabyIconProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M10 3.5C10 2.67 10.67 2 11.5 2H12.5C13.33 2 14 2.67 14 3.5V5H10V3.5Z"
        fill="#BAE6FD"
        stroke="#0284C7"
        strokeWidth="1.5"
      />
      <rect x="8.5" y="5" width="7" height="2.4" rx="1" fill="#E0F2FE" stroke="#0284C7" strokeWidth="1.5" />
      <path
        d="M8.5 7.4H15.5L16.5 9.8V19.2C16.5 20.47 15.47 21.5 14.2 21.5H9.8C8.53 21.5 7.5 20.47 7.5 19.2V9.8L8.5 7.4Z"
        fill="#E0F2FE"
        stroke="#0284C7"
        strokeWidth="1.5"
        strokeLinejoin="round"
      />
      <path d="M8.3 14.5H15.7V19C15.7 19.9 15 20.6 14.1 20.6H9.9C9 20.6 8.3 19.9 8.3 19V14.5Z" fill="#7DD3FC" />
      <path d="M10 11.2H12.2M10 13.8H11.6M10 16.4H12.2" stroke="#0369A1" strokeWidth="1.3" strokeLinecap="round" />
    </svg>
  );
}

/** 수면 초승달 + 작은 별 (코지 인디고) */
export function IconBabyMoon({ size = 20 }: BabyIconProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M15.8 14.8A6.5 6.5 0 0 1 9.2 5.2A7 7 0 1 0 18.8 14.8A6.3 6.3 0 0 1 15.8 14.8Z"
        fill="#C7D2FE"
        stroke="#4F46E5"
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path
        d="M16.5 4.2V6.8M15.2 5.5H17.8"
        stroke="#6366F1"
        strokeWidth="1.4"
        strokeLinecap="round"
      />
      <circle cx="19.2" cy="9.2" r="1" fill="#818CF8" />
    </svg>
  );
}

/** 기저귀 (웜 앰버) */
export function IconBabyDiaper({ size = 20 }: BabyIconProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M4.5 7.5C4.5 6.4 5.4 5.5 6.5 5.5H17.5C18.6 5.5 19.5 6.4 19.5 7.5V10.5C19.5 15.2 16.2 19 12 19C7.8 19 4.5 15.2 4.5 10.5V7.5Z"
        fill="#FEF3C7"
        stroke="#D97706"
        strokeWidth="1.5"
        strokeLinejoin="round"
      />
      <path d="M4.5 9.2H8.2C8.9 9.2 9.5 9.8 9.5 10.5V11.2" stroke="#D97706" strokeWidth="1.4" strokeLinecap="round" />
      <path d="M19.5 9.2H15.8C15.1 9.2 14.5 9.8 14.5 10.5V11.2" stroke="#D97706" strokeWidth="1.4" strokeLinecap="round" />
      <path d="M9 14.8C10.2 16 13.8 16 15 14.8" stroke="#F59E0B" strokeWidth="1.3" strokeLinecap="round" />
    </svg>
  );
}

/** 이유식 그릇 + 스푼 (민트 그린) */
export function IconBabyBowl({ size = 20 }: BabyIconProps) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path
        d="M4.5 12H19.5C19.5 16.4 16.2 19.5 12 19.5C7.8 19.5 4.5 16.4 4.5 12Z"
        fill="#D1FAE5"
        stroke="#059669"
        strokeWidth="1.5"
        strokeLinejoin="round"
      />
      <path d="M8.5 19.5H15.5" stroke="#059669" strokeWidth="1.5" strokeLinecap="round" />
      <path d="M14.2 12L18.4 5.4" stroke="#059669" strokeWidth="1.5" strokeLinecap="round" />
      <circle cx="19" cy="4.6" r="1.4" fill="#A7F3D0" stroke="#059669" strokeWidth="1.3" />
      <path d="M8.5 9.2C8.5 8.2 9.4 7.8 9.4 6.8M11.6 9.2C11.6 8.2 12.5 7.8 12.5 6.8" stroke="#10B981" strokeWidth="1.3" strokeLinecap="round" />
    </svg>
  );
}
