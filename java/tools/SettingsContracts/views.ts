import {
  ConfigSection, JobDisplayMode, SafeOBSettingsDto, CustomizationOBSettings,
} from '../../../openbullet2-web-client/src/app/main/dtos/settings/ob-settings.dto';

// Keep the standalone check independent of Angular's node_modules.
declare function require(module: 'node:fs'): { readFileSync(path: string, encoding: 'utf8'): string };

type Guard<T> = (value: unknown) => value is T;
type Shape<T> = { [K in keyof T]-?: Guard<T[K]> };
function exact<T extends object>(fields: Shape<T>): Guard<T> {
  const keys = Object.keys(fields) as (keyof T)[];
  return (value): value is T => typeof value === 'object' && value !== null && !Array.isArray(value)
    && Object.keys(value).length === keys.length
    && keys.every(k => Object.hasOwn(value, k) && fields[k]((value as Record<keyof T, unknown>)[k]));
}

const bool = (v: unknown): v is boolean => typeof v === 'boolean';
const text = (v: unknown): v is string => typeof v === 'string';
const int32 = (v: unknown): v is number =>
  typeof v === 'number' && Number.isInteger(v) && v >= -2147483648 && v <= 2147483647;
const sections = Object.values(ConfigSection);
const modes = Object.values(JobDisplayMode);
const safe = exact<SafeOBSettingsDto>({
  generalSettings: exact<SafeOBSettingsDto['generalSettings']>({
    configSectionOnLoad: (v): v is ConfigSection => sections.some(s => s === v),
    defaultJobDisplayMode: (v): v is JobDisplayMode => modes.some(m => m === v),
    jobManagerUpdateInterval: int32,
  }),
  customizationSettings: exact<SafeOBSettingsDto['customizationSettings']>({
    wordWrap: bool, playSoundOnHit: bool,
  }),
});
const appearance = exact<CustomizationOBSettings>({
  theme: text, monacoTheme: text, wordWrap: bool, playSoundOnHit: bool,
});

const rows = require('node:fs').readFileSync('java/openbullet-settings/src/test/resources/safe-settings.tsv', 'utf8')
  .trimEnd().split(/\r?\n/);
const seen = new Set<string>();
for (const [index, row] of rows.entries()) {
  const columns = row.split('\t');
  const limited: unknown = JSON.parse(columns[1]);
  const full: unknown = JSON.parse(columns[2]);
  if (columns.length !== 3 || !safe(limited) || !appearance(full)) {
    throw new Error(`Invalid view at row ${index + 1}`);
  }
  const general = limited.generalSettings;
  seen.add(JSON.stringify([general.configSectionOnLoad, general.defaultJobDisplayMode]));
  const shared = limited.customizationSettings;
  if (shared.wordWrap !== full.wordWrap || shared.playSoundOnHit !== full.playSoundOnHit) {
    throw new Error(`Inconsistent appearance at row ${index + 1}`);
  }
  if (safe({ ...limited, securitySettings: {} })
      || safe({ ...limited, generalSettings: { ...general, jobManagerUpdateInterval: '1000' } })
      || safe({ ...limited, generalSettings: { ...general, configSectionOnLoad: 'invalid' } })
      || safe({ ...limited, customizationSettings: full })
      || appearance({ ...full, backgroundImagePath: 'local-only' })
      || appearance({ ...full, wordWrap: null })) {
    throw new Error('Invalid settings passed validation');
  }
}
for (const section of sections) {
  for (const mode of modes) {
    if (!seen.has(JSON.stringify([section, mode]))) throw new Error('Missing enum combination');
  }
}
console.log(`TypeScript verified ${rows.length} pairs of settings views.`);
