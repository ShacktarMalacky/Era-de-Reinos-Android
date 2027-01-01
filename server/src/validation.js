import { COMMAND_TYPES, PROTOCOL_VERSION } from './engine.js';

export const MAX_BODY_BYTES = 64 * 1024;
export const MAX_COMMANDS = 600;
const VALID_TYPES = new Set(Object.values(COMMAND_TYPES));

export function sanitizeAlias(raw) {
  if (typeof raw !== 'string') return 'Soberano';
  const cleaned = raw
    .replace(/[\u0000-\u001F\u007F<>]/g, '')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 20);
  return cleaned.length >= 2 ? cleaned : 'Soberano';
}

export function validateProtocolVersion(rawVersion) {
  const version = Number(rawVersion);
  if (!Number.isInteger(version) || version !== PROTOCOL_VERSION) {
    return {
      ok: false,
      status: 426,
      code: 'INCOMPATIBLE_VERSION',
      message: `Versión de protocolo incompatible. Se requiere ${PROTOCOL_VERSION}.`,
    };
  }
  return { ok: true, version };
}

export function validateIdempotencyKey(rawKey) {
  if (typeof rawKey !== 'string') return null;
  const key = rawKey.trim();
  if (key.length < 12 || key.length > 100) return null;
  if (!/^[A-Za-z0-9._:-]+$/.test(key)) return null;
  return key;
}

export function validateCommands(commands) {
  if (!Array.isArray(commands)) {
    return { ok: false, message: 'El campo "commands" debe ser un arreglo.' };
  }
  if (commands.length === 0) {
    return { ok: false, message: 'Debes enviar al menos un comando.' };
  }
  if (commands.length > MAX_COMMANDS) {
    return { ok: false, message: `Demasiados comandos (máximo ${MAX_COMMANDS}).` };
  }
  const normalized = [];
  for (let i = 0; i < commands.length; i++) {
    const cmd = commands[i];
    if (!cmd || typeof cmd !== 'object') {
      return { ok: false, message: `Comando inválido en índice ${i}.` };
    }
    const type = cmd.type;
    if (typeof type !== 'string' || !VALID_TYPES.has(type)) {
      return { ok: false, message: `Tipo de comando inválido en índice ${i}.` };
    }
    if (type === COMMAND_TYPES.END_YEAR) {
      normalized.push({ type, provinceId: -1 });
    } else {
      const pid = cmd.provinceId;
      if (!Number.isInteger(pid) || pid < 0 || pid > 15) {
        return { ok: false, message: `provinceId inválido en índice ${i}.` };
      }
      normalized.push({ type, provinceId: pid });
    }
  }
  return { ok: true, commands: normalized };
}

export function parsePagination(searchParams) {
  const rawPage = Number(searchParams.get('page') ?? '1');
  const rawSize = Number(searchParams.get('pageSize') ?? '20');
  const page = Number.isInteger(rawPage) && rawPage >= 1 ? Math.min(rawPage, 10000) : 1;
  const pageSize = Number.isInteger(rawSize) && rawSize >= 1 ? Math.min(rawSize, 50) : 20;
  return { page, pageSize };
}
