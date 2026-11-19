import type { CSSProperties, ReactNode } from 'react';
import type { VisualizerProps } from '@app/engine/traceTypes';
import { BoxGroup, type Box } from '@app/primitives/BoxGroup';
import { tl, useLang, type Lang } from '@app/i18n';

const LABELS = {
  runHint: {
    en: 'Run the code to watch request fields being bound onto Java objects, and the object coming back out as JSON.',
    ru: 'Запустите код, чтобы увидеть, как поля запроса привязываются к Java-объектам и как объект уходит обратно в виде JSON.',
  },
  configTitle: { en: 'configuration', ru: 'конфигурация' },
  requestTitle: { en: 'request fields', ru: 'поля запроса' },
  entityTitle: { en: 'Customer entity (database)', ru: 'сущность Customer (база данных)' },
  responseTitle: { en: 'response body', ru: 'тело ответа' },
  valveTitle: { en: "Tomcat's AccessLogValve", ru: 'AccessLogValve Tomcat' },
  noRequest: { en: 'no request in flight', ru: 'запроса сейчас нет' },
  noFields: { en: 'no fields', ru: 'полей нет' },
  bindsOnto: { en: 'binds onto', ru: 'привязка к' },
  returns: { en: 'returns', ru: 'возвращает' },
  failOnUnknown: { en: 'FAIL_ON_UNKNOWN_PROPERTIES', ru: 'FAIL_ON_UNKNOWN_PROPERTIES' },
  allowed: { en: 'setAllowedFields', ru: 'setAllowedFields' },
  disallowed: { en: 'setDisallowedFields', ru: 'setDisallowedFields' },
  notSet: { en: 'not set', ru: 'не задано' },
  patched: { en: 'CVE-2022-22965 fixed', ru: 'CVE-2022-22965 исправлен' },
  vulnerable: { en: 'vulnerable to CVE-2022-22965', ru: 'уязвим к CVE-2022-22965' },
  webshell: { en: '⚠ writes JSP into the web root', ru: '⚠ пишет JSP в веб-корень' },
  changed: { en: 'changed', ru: 'изменено' },
  leaked: { en: '⚠ leaked', ru: '⚠ утекло' },
  jsonIgnore: { en: '@JsonIgnore', ru: '@JsonIgnore' },
  channel: {
    json: { en: 'JSON → Jackson', ru: 'JSON → Jackson' },
    form: { en: 'form → WebDataBinder', ru: 'форма → WebDataBinder' },
    none: { en: 'no body', ru: 'без тела' },
  },
  target: {
    entity: { en: 'Customer entity', ru: 'сущность Customer' },
    dto: { en: 'request DTO', ru: 'DTO запроса' },
  },
  view: {
    entity: { en: 'the entity', ru: 'сущность' },
    jsonIgnore: { en: 'entity + @JsonIgnore', ru: 'сущность + @JsonIgnore' },
    dto: { en: 'response DTO', ru: 'DTO ответа' },
  },
  kind: {
    client: { en: 'client may set', ru: 'клиенту можно' },
    server: { en: 'server decides', ru: 'решает сервер' },
    secret: { en: 'secret', ru: 'секрет' },
  },
  verdict: {
    pending: { en: '…', ru: '…' },
    bound: { en: 'bound', ru: 'привязано' },
    massAssigned: { en: '⚠ mass-assigned', ru: '⚠ mass assignment' },
    ignored: { en: 'ignored', ru: 'проигнорировано' },
    rejected: { en: '✗ rejected (400)', ru: '✗ отклонено (400)' },
    skipped: { en: 'not bound', ru: 'не привязано' },
    disallowed: { en: 'dropped by binder', ru: 'отброшено binder' },
    blocked: { en: 'path refused', ru: 'путь запрещён' },
    classLoader: { en: '⚠ ClassLoader reached', ru: '⚠ ClassLoader достигнут' },
  },
  statRequests: { en: 'requests', ru: 'запросов' },
  statRejected: { en: 'rejected', ru: 'отклонено' },
  statMass: { en: 'mass-assigned', ru: 'mass assignment' },
  statExposed: { en: 'secrets sent', ru: 'секретов отдано' },
  statStopped: { en: 'stopped by binder', ru: 'остановлено binder' },
  statLoader: { en: 'ClassLoader writes', ru: 'записей в ClassLoader' },
  statShells: { en: 'webshells', ru: 'веб-шеллов' },
};

type Verdict = keyof typeof LABELS.verdict;
type Kind = keyof typeof LABELS.kind;
type Channel = keyof typeof LABELS.channel;
type TargetKey = keyof typeof LABELS.target;
type ViewKey = keyof typeof LABELS.view;

interface Config {
  target: TargetKey;
  failOnUnknown: boolean;
  allowedFields: string[];
  disallowedFields: string[];
  springVersion: string;
  patched: boolean;
  jdk: number;
  view: ViewKey;
}
interface EntityField {
  name: string;
  value: string;
  kind: Kind;
  jsonIgnore: boolean;
  changed: boolean;
}
interface RequestField {
  name: string;
  value: string;
  verdict: Verdict;
}
interface Request {
  method: string;
  path: string;
  channel: Channel;
  fields: RequestField[];
}
interface ResponseField {
  field: string;
  value: string;
  leaked: boolean;
}
interface Response {
  status: number;
  fields: ResponseField[];
}
interface Valve {
  directory: string;
  prefix: string;
  suffix: string;
  pattern: string;
  touched: boolean;
  webshell: boolean;
}
interface Stats {
  requests: number;
  rejected: number;
  massAssigned: number;
  exposed: number;
  stopped: number;
  classLoaderWrites: number;
  webshells: number;
}
interface BindingState {
  config: Config;
  entity: EntityField[];
  request?: Request;
  response?: Response;
  valve: Valve;
  stats: Stats;
}

const BAD_VERDICTS = new Set<Verdict>(['massAssigned', 'classLoader']);
const SAFE_VERDICTS = new Set<Verdict>(['ignored', 'rejected', 'disallowed', 'blocked']);

export default function PropertyBindingVisualizer({ event }: VisualizerProps) {
  const lang = useLang((s) => s.lang);
  const state = event?.state as BindingState | undefined;
  if (!state) {
    return <div style={hintStyle}>{tl(LABELS.runHint, lang)}</div>;
  }
  const highlight = new Set(event?.highlight ?? []);
  const { config, request, response, valve, stats } = state;

  return (
    <div style={wrapStyle}>
      <div>
        <div style={sectionLabelStyle}>{tl(LABELS.configTitle, lang)}</div>
        <div style={chipRowStyle}>
          <Chip hl={highlight.has('config:target')} good={config.target === 'dto'}>
            {tl(LABELS.bindsOnto, lang)}: {tl(LABELS.target[config.target], lang)}
          </Chip>
          <Chip hl={highlight.has('config:failOnUnknown')} good={config.failOnUnknown}>
            {tl(LABELS.failOnUnknown, lang)} = {String(config.failOnUnknown)}
          </Chip>
          <Chip hl={highlight.has('config:allowedFields')} good={config.allowedFields.length > 0}>
            {tl(LABELS.allowed, lang)}:{' '}
            {config.allowedFields.length > 0 ? config.allowedFields.join(', ') : tl(LABELS.notSet, lang)}
          </Chip>
          {config.disallowedFields.length > 0 && (
            <Chip hl={highlight.has('config:disallowedFields')} good={false}>
              {tl(LABELS.disallowed, lang)}: {config.disallowedFields.join(', ')}
            </Chip>
          )}
          <Chip
            hl={highlight.has('config:springVersion') || highlight.has('config:jdk')}
            good={config.patched || config.jdk < 9}
          >
            Spring {config.springVersion} · JDK {config.jdk} ·{' '}
            {tl(config.patched ? LABELS.patched : LABELS.vulnerable, lang)}
          </Chip>
          <Chip hl={highlight.has('config:view')} good={config.view === 'dto'}>
            {tl(LABELS.returns, lang)}: {tl(LABELS.view[config.view], lang)}
          </Chip>
        </div>
      </div>

      {request ? (
        <div style={bannerStyle}>
          <span style={methodStyle}>{request.method}</span>
          <span style={pathStyle}>{request.path}</span>
          <span style={chipStyle}>{tl(LABELS.channel[request.channel], lang)}</span>
          {response && (
            <span
              style={{
                ...statusStyle,
                color: response.status >= 400 ? 'var(--bad)' : 'var(--good)',
              }}
            >
              {response.status}
            </span>
          )}
        </div>
      ) : (
        <div style={{ ...bannerStyle, opacity: 0.5 }}>{tl(LABELS.noRequest, lang)}</div>
      )}

      {request && request.fields.length > 0 && (
        <div>
          <div style={sectionLabelStyle}>{tl(LABELS.requestTitle, lang)}</div>
          <div style={fieldListStyle}>
            {request.fields.map((f) => (
              <div
                key={f.name}
                style={{
                  ...fieldRowStyle,
                  background: highlight.has(`field:${f.name}`) ? 'var(--viz-highlight)' : 'var(--viz-box)',
                }}
              >
                <span style={fieldNameStyle}>
                  {f.name}={f.value === '' ? '""' : f.value}
                </span>
                <span style={{ ...verdictStyle, color: verdictColor(f.verdict) }}>
                  {tl(LABELS.verdict[f.verdict], lang)}
                </span>
              </div>
            ))}
          </div>
        </div>
      )}

      <div>
        <div style={sectionLabelStyle}>{tl(LABELS.entityTitle, lang)}</div>
        <BoxGroup boxes={entityBoxes(state, highlight, lang)} />
      </div>

      {response && (
        <div>
          <div style={sectionLabelStyle}>
            {tl(LABELS.responseTitle, lang)} · {response.status}
          </div>
          {response.fields.length > 0 ? (
            <BoxGroup
              boxes={response.fields.map((f) => ({
                id: `response-${f.field}`,
                title: `"${f.field}": ${f.value}`,
                subtitle: f.leaked ? tl(LABELS.leaked, lang) : undefined,
                highlighted: f.leaked || highlight.has(`response:${f.field}`),
              }))}
            />
          ) : (
            <span style={emptyStyle}>{tl(LABELS.noFields, lang)}</span>
          )}
        </div>
      )}

      {valve.touched && (
        <div
          style={{
            ...valveStyle,
            borderColor: valve.webshell ? 'var(--bad)' : 'var(--border)',
            background: highlight.has('valve') ? 'var(--viz-highlight)' : 'var(--viz-box)',
          }}
        >
          <div style={sectionLabelStyle}>{tl(LABELS.valveTitle, lang)}</div>
          {(['directory', 'prefix', 'suffix', 'pattern'] as const).map((k) => (
            <div key={k} style={valveRowStyle}>
              <span style={{ opacity: 0.6 }}>{k}</span> {valve[k] || '—'}
            </div>
          ))}
          {valve.webshell && (
            <div style={{ color: 'var(--bad)', fontWeight: 600, fontSize: 12, marginTop: 4 }}>
              {tl(LABELS.webshell, lang)}
            </div>
          )}
        </div>
      )}

      <div style={statsStyle}>
        <Stat label={tl(LABELS.statRequests, lang)} value={stats.requests} />
        <Stat label={tl(LABELS.statRejected, lang)} value={stats.rejected} />
        <Stat label={tl(LABELS.statStopped, lang)} value={stats.stopped} />
        <Stat label={tl(LABELS.statMass, lang)} value={stats.massAssigned} bad />
        <Stat label={tl(LABELS.statExposed, lang)} value={stats.exposed} bad />
        <Stat label={tl(LABELS.statLoader, lang)} value={stats.classLoaderWrites} bad />
        <Stat label={tl(LABELS.statShells, lang)} value={stats.webshells} bad />
      </div>
    </div>
  );
}

function entityBoxes(state: BindingState, highlight: Set<string>, lang: Lang): Box[] {
  const ignoreShown = state.config.view === 'jsonIgnore';
  return state.entity.map((f) => {
    const parts = [tl(LABELS.kind[f.kind], lang)];
    if (ignoreShown && f.jsonIgnore) parts.push(tl(LABELS.jsonIgnore, lang));
    if (f.changed) parts.push(`⚠ ${tl(LABELS.changed, lang)}`);
    return {
      id: `entity-${f.name}`,
      title: `${f.name}: ${f.value}`,
      subtitle: parts.join(' · '),
      highlighted: highlight.has(`entity:${f.name}`) || f.changed,
    };
  });
}

function verdictColor(v: Verdict) {
  if (BAD_VERDICTS.has(v)) return 'var(--bad)';
  if (SAFE_VERDICTS.has(v)) return 'var(--good)';
  return 'inherit';
}

function Chip({ children, good, hl }: { children: ReactNode; good: boolean; hl: boolean }) {
  return (
    <span
      style={{
        ...chipStyle,
        color: good ? 'var(--good)' : 'var(--bad)',
        borderColor: good ? 'var(--good)' : 'var(--border)',
        background: hl ? 'var(--viz-highlight)' : 'var(--viz-badge)',
      }}
    >
      {children}
    </span>
  );
}

function Stat({ label, value, bad }: { label: string; value: number; bad?: boolean }) {
  return (
    <div style={statStyle}>
      <div style={statLabelStyle}>{label}</div>
      <div style={{ ...statValueStyle, color: bad && value > 0 ? 'var(--bad)' : 'inherit' }}>
        {value}
      </div>
    </div>
  );
}

const wrapStyle: CSSProperties = { display: 'flex', flexDirection: 'column', gap: 14 };
const chipRowStyle: CSSProperties = { display: 'flex', gap: 6, flexWrap: 'wrap' };
const chipStyle: CSSProperties = {
  fontSize: 11,
  padding: '1px 6px',
  borderRadius: 4,
  border: '1px solid var(--border)',
  background: 'var(--viz-badge)',
  fontFamily: 'monospace',
};
const bannerStyle: CSSProperties = {
  display: 'flex',
  alignItems: 'baseline',
  gap: 10,
  flexWrap: 'wrap',
  padding: '8px 12px',
  borderRadius: 8,
  background: 'var(--viz-box)',
  border: '1px solid var(--viz-active)',
};
const methodStyle: CSSProperties = { fontWeight: 700, fontSize: 15, fontFamily: 'monospace' };
const pathStyle: CSSProperties = { fontFamily: 'monospace', fontSize: 13, opacity: 0.8 };
const statusStyle: CSSProperties = { marginLeft: 'auto', fontWeight: 700, fontFamily: 'monospace' };
const fieldListStyle: CSSProperties = { display: 'flex', flexDirection: 'column', gap: 4 };
const fieldRowStyle: CSSProperties = {
  display: 'flex',
  justifyContent: 'space-between',
  gap: 10,
  padding: '3px 8px',
  borderRadius: 4,
  border: '1px solid var(--border)',
};
const fieldNameStyle: CSSProperties = { fontFamily: 'monospace', fontSize: 12, wordBreak: 'break-all' };
const verdictStyle: CSSProperties = { fontSize: 12, fontWeight: 600, whiteSpace: 'nowrap' };
const valveStyle: CSSProperties = { border: '1px solid var(--border)', borderRadius: 6, padding: '6px 10px' };
const valveRowStyle: CSSProperties = { fontFamily: 'monospace', fontSize: 12 };
const statsStyle: CSSProperties = { display: 'flex', gap: 18, flexWrap: 'wrap' };
const statStyle: CSSProperties = { textAlign: 'center' };
const statLabelStyle: CSSProperties = { fontSize: 11, opacity: 0.6 };
const statValueStyle: CSSProperties = { fontSize: 18, fontWeight: 700, fontFamily: 'monospace' };
const sectionLabelStyle: CSSProperties = { fontSize: 11, opacity: 0.6, marginBottom: 6 };
const emptyStyle: CSSProperties = { fontSize: 12, opacity: 0.5 };
const hintStyle: CSSProperties = { opacity: 0.5, fontSize: 14, padding: 16 };
