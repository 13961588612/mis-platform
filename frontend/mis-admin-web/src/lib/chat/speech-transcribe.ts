/**
 * Copilot 语音转写：multipart → BFF → ai-platform ASR。
 * 不走附件上传，音频不进会话。
 */

import api from '@/lib/api/client';

export const SPEECH_MAX_SECONDS = 60;
export const SPEECH_MAX_BYTES = 2 * 1024 * 1024;

export const INSECURE_MIC_HINT =
  '浏览器拦截了麦克风（内网 http://IP 时 Chrome 可能拦截，可换 https 或把本源加入不安全源白名单）';

export function appendTranscript(prev: string, text: string): string {
  const t = text.trim();
  if (!t) return prev;
  const cur = prev.replace(/\s+$/, '');
  if (!cur) return t;
  return `${cur} ${t}`;
}

export function isInsecureMicContext(): boolean {
  return typeof globalThis !== 'undefined' && globalThis.isSecureContext === false;
}

type LegacyGetUserMedia = (
  constraints: MediaStreamConstraints,
  success: (stream: MediaStream) => void,
  error: (err: Error) => void,
) => void;

/** 取麦：现代 API → 旧前缀；http://IP 下 Chrome 会藏掉 mediaDevices，不要误报成「浏览器不支持」。 */
export async function getMicrophoneStream(): Promise<MediaStream> {
  if (typeof navigator === 'undefined') {
    throw Object.assign(new Error('当前浏览器无法录音'), { name: 'NotSupportedError' });
  }
  const modern = navigator.mediaDevices?.getUserMedia?.bind(navigator.mediaDevices);
  if (modern) {
    return modern({ audio: true });
  }
  const nav = navigator as Navigator & {
    getUserMedia?: LegacyGetUserMedia;
    webkitGetUserMedia?: LegacyGetUserMedia;
    mozGetUserMedia?: LegacyGetUserMedia;
  };
  const legacy = nav.getUserMedia ?? nav.webkitGetUserMedia ?? nav.mozGetUserMedia;
  if (legacy) {
    return new Promise((resolve, reject) => {
      try {
        legacy.call(navigator, { audio: true }, resolve, reject);
      } catch (e) {
        reject(e);
      }
    });
  }
  throw Object.assign(new Error('getUserMedia is not available'), {
    name: isInsecureMicContext() ? 'SecurityError' : 'NotSupportedError',
  });
}

export function mapMicError(err: unknown): string {
  const name = err && typeof err === 'object' && 'name' in err ? String((err as { name: string }).name) : '';
  const message = err instanceof Error ? err.message : String(err ?? '');
  if (name === 'NotAllowedError' || name === 'PermissionDeniedError') {
    return '未获得麦克风权限';
  }
  if (name === 'NotFoundError') {
    return '没有找到麦克风';
  }
  if (name === 'SecurityError' || /secure|insecure|https/i.test(message)) {
    return INSECURE_MIC_HINT;
  }
  if (name === 'NotSupportedError' || /getUserMedia|mediaDevices/i.test(message)) {
    return isInsecureMicContext() ? INSECURE_MIC_HINT : '当前浏览器无法录音';
  }
  return message || '无法开始录音';
}

export function toSpeechFile(blob: Blob): File {
  const raw = (blob.type || '').split(';')[0].trim().toLowerCase();
  const mime =
    !raw || raw === 'application/octet-stream' || raw === 'video/webm' ? 'audio/webm' : raw;
  const ext = mime.includes('ogg')
    ? 'ogg'
    : mime.includes('mp4')
      ? 'mp4'
      : mime.includes('mpeg')
        ? 'mp3'
        : mime.includes('wav')
          ? 'wav'
          : 'webm';
  return new File([blob], `voice.${ext}`, { type: mime });
}

export async function transcribeSpeech(blob: Blob, durationMs: number): Promise<string> {
  if (blob.size > SPEECH_MAX_BYTES) {
    throw new Error(`录音过大（上限 ${SPEECH_MAX_BYTES / 1024 / 1024}MB）`);
  }
  if (blob.size === 0) {
    throw new Error('录音为空');
  }
  const file = toSpeechFile(blob);
  const form = new FormData();
  form.append('file', file);
  form.append('duration_ms', String(Math.round(durationMs)));

  const res = await api.post<{ code: number; message?: string; data?: { text?: string } }>(
    '/agent-ops/speech/transcribe',
    form,
  );
  if (res.data.code !== 0 || !res.data.data?.text?.trim()) {
    throw new Error(res.data.message || '没有识别到文字，请再试一次');
  }
  return res.data.data.text.trim();
}
