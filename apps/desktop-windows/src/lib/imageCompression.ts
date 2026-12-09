export interface CompressedImageResult {
  blob: Blob;
  mimeType: string;
  extension: 'webp' | 'jpg';
  sizeBytes: number;
}

export interface CompressImageOptions {
  maxDimension?: number;
  quality?: number;
  maxInputBytes?: number;
  maxOutputBytes?: number;
}

const DEFAULT_MAX_DIMENSION = 1600;
const DEFAULT_QUALITY = 0.82;
const DEFAULT_MAX_INPUT_BYTES = 15 * 1024 * 1024;
const DEFAULT_MAX_OUTPUT_BYTES = 5 * 1024 * 1024;

function canvasToBlob(canvas: HTMLCanvasElement, mimeType: string, quality: number): Promise<Blob | null> {
  return new Promise((resolve) => {
    canvas.toBlob((blob) => resolve(blob), mimeType, quality);
  });
}

async function decodeImage(
  file: File
): Promise<{ width: number; height: number; draw: (ctx: CanvasRenderingContext2D, w: number, h: number) => void; cleanup: () => void }> {
  if (typeof createImageBitmap === 'function') {
    const bitmap = await createImageBitmap(file);
    return {
      width: bitmap.width,
      height: bitmap.height,
      draw: (ctx, w, h) => ctx.drawImage(bitmap, 0, 0, w, h),
      cleanup: () => bitmap.close(),
    };
  }

  const objectUrl = URL.createObjectURL(file);
  try {
    const img = await new Promise<HTMLImageElement>((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () => reject(new Error('이미지를 불러올 수 없습니다.'));
      el.src = objectUrl;
    });
    return {
      width: img.naturalWidth || img.width,
      height: img.naturalHeight || img.height,
      draw: (ctx, w, h) => ctx.drawImage(img, 0, 0, w, h),
      cleanup: () => URL.revokeObjectURL(objectUrl),
    };
  } catch (err) {
    URL.revokeObjectURL(objectUrl);
    throw err;
  }
}

/**
 * 외부 라이브러리 없이 Canvas API로 이미지를 리사이즈·압축(WebP 우선, 미지원 시 JPEG 폴백)합니다.
 */
export async function compressImageFile(
  file: File,
  options?: CompressImageOptions
): Promise<CompressedImageResult> {
  if (!file.type.startsWith('image/')) {
    throw new Error('이미지 파일만 첨부할 수 있습니다.');
  }

  const maxInputBytes = options?.maxInputBytes ?? DEFAULT_MAX_INPUT_BYTES;
  if (file.size > maxInputBytes) {
    throw new Error(`원본 이미지가 너무 큽니다 (최대 ${Math.round(maxInputBytes / 1024 / 1024)}MB).`);
  }

  const maxDimension = options?.maxDimension ?? DEFAULT_MAX_DIMENSION;
  const quality = options?.quality ?? DEFAULT_QUALITY;
  const maxOutputBytes = options?.maxOutputBytes ?? DEFAULT_MAX_OUTPUT_BYTES;

  const source = await decodeImage(file);
  try {
    const scale = Math.min(1, maxDimension / Math.max(source.width, source.height, 1));
    const targetWidth = Math.max(1, Math.round(source.width * scale));
    const targetHeight = Math.max(1, Math.round(source.height * scale));

    const canvas = document.createElement('canvas');
    canvas.width = targetWidth;
    canvas.height = targetHeight;

    const ctx = canvas.getContext('2d');
    if (!ctx) {
      throw new Error('이미지 압축을 위한 캔버스 컨텍스트를 생성할 수 없습니다.');
    }

    source.draw(ctx, targetWidth, targetHeight);

    let blob = await canvasToBlob(canvas, 'image/webp', quality);
    let extension: 'webp' | 'jpg' = 'webp';
    let mimeType = 'image/webp';

    if (!blob || blob.type !== 'image/webp') {
      blob = await canvasToBlob(canvas, 'image/jpeg', quality);
      extension = 'jpg';
      mimeType = 'image/jpeg';
    }

    if (!blob) {
      throw new Error('이미지 압축에 실패했습니다.');
    }
    if (blob.size > maxOutputBytes) {
      throw new Error(`압축 후 이미지가 제한 크기(${Math.round(maxOutputBytes / 1024 / 1024)}MB)를 초과했습니다.`);
    }

    return {
      blob,
      mimeType,
      extension,
      sizeBytes: blob.size,
    };
  } finally {
    source.cleanup();
  }
}
