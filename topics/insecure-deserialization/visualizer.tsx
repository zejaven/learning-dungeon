import type { CSSProperties } from 'react';
import type { VisualizerProps } from '@app/engine/traceTypes';
import { BoxGroup, type Box } from '@app/primitives/BoxGroup';
import { LinkedNodes, type LinkedNode } from '@app/primitives/LinkedNodes';
import { tl, useLang, type Lang } from '@app/i18n';

const LABELS = {
  runHint: {
    en: 'Run the code to watch which classes the bytes or the JSON pick, what runs while the object is rebuilt, and where a filter stops it.',
    ru: 'Запустите код, чтобы увидеть, какие классы выбирают байты или JSON, что выполняется во время восстановления объекта и где его останавливает фильтр.',
  },
  config: { en: 'configuration', ru: 'настройки' },
  noFilter: { en: 'ObjectInputFilter: none', ru: 'ObjectInputFilter: нет' },
  filter: { en: 'ObjectInputFilter', ru: 'ObjectInputFilter' },
  mapper: { en: 'ObjectMapper', ru: 'ObjectMapper' },
  noMapper: { en: 'ObjectMapper: no polymorphic typing configured', ru: 'ObjectMapper: полиморфная типизация не настроена' },
  validator: { en: 'validator allows', ru: 'валидатор разрешает' },
  input: { en: 'what arrived over the wire', ru: 'что пришло по сети' },
  expects: { en: 'the caller expects', ru: 'вызывающий код ждёт' },
  bytes: { en: 'bytes', ru: 'байт' },
  encodes: { en: 'encodes', ru: 'кодирует' },
  classes: { en: 'classes the input chose', ru: 'классы, которые выбрал ввод' },
  chain: { en: 'code that ran inside the read', ru: 'код, выполнившийся внутри чтения' },
  noChain: { en: 'nothing has run yet', ru: 'пока ничего не выполнилось' },
  effects: { en: 'already happened - a later check cannot undo it', ru: 'уже случилось - поздняя проверка это не отменит' },
  result: { en: 'result', ru: 'результат' },
  depth: { en: 'depth', ru: 'глубина' },
  statReads: { en: 'reads', ru: 'чтений' },
  statExecuted: { en: 'sinks reached', ru: 'опасных вызовов' },
  statBlocked: { en: 'blocked', ru: 'заблокировано' },
  statReturned: { en: 'returned', ru: 'отдано' },
  styles: {
    none: { en: 'no filter', ru: 'без фильтра' },
    allowlist: { en: 'allowlist', ru: 'белый список' },
    denylist: { en: 'denylist', ru: 'чёрный список' },
    limits: { en: 'limits only', ru: 'только лимиты' },
  },
  verdicts: {
    unchecked: { en: 'unchecked', ru: 'не проверен' },
    allowed: { en: 'ALLOWED', ru: 'ALLOWED' },
    undecided: { en: 'UNDECIDED → passes', ru: 'UNDECIDED → проходит' },
    rejected: { en: 'REJECTED', ru: 'REJECTED' },
  },
  roles: {
    expected: { en: 'expected', ru: 'ожидаемый' },
    jdk: { en: 'JDK', ru: 'JDK' },
    gadget: { en: 'gadget', ru: 'гаджет' },
    domain: { en: 'domain', ru: 'домен' },
    own: { en: 'your code', ru: 'ваш код' },
    sink: { en: 'sink', ru: 'опасный вызов' },
  },
  statuses: {
    pending: { en: 'reading…', ru: 'чтение…' },
    returned: { en: 'object returned to the caller', ru: 'объект отдан вызывающему коду' },
    'cast-failed': { en: 'ClassCastException - after the graph was built', ru: 'ClassCastException - после постройки графа' },
    rejected: { en: 'rejected before instantiation', ru: 'отклонено до создания объекта' },
    failed: { en: 'read failed', ru: 'чтение упало' },
  },
};

type Verdict = keyof typeof LABELS.verdicts;
type Role = keyof typeof LABELS.roles;
type Status = keyof typeof LABELS.statuses;
type FilterStyle = keyof typeof LABELS.styles;

interface ClassEntry {
  name: string;
  role: Role;
  depth: number;
  count: number;
  verdict: Verdict;
  reason: string | null;
}
interface ChainStep {
  step: string;
  role: Role;
}
interface Effect {
  kind: 'validation' | 'command' | 'jndi';
  text: string;
}
interface DeserState {
  channel: 'none' | 'java' | 'json';
  config: {
    filter: string | null;
    filterStyle: FilterStyle;
    mapper: string | null;
    declaredType: string | null;
    validator: string | null;
  };
  expected?: string | null;
  input?: {
    kind: 'bytes' | 'json';
    text: string;
    size: number;
    hex: string | null;
    described: string | null;
  } | null;
  classes: ClassEntry[];
  chain: ChainStep[];
  effects: Effect[];
  result?: { status: Status; type: string | null; message: string | null } | null;
  stats: { reads: number; executed: number; blocked: number; returned: number };
}

export default function DeserializationVisualizer({ event }: VisualizerProps) {
  const lang = useLang((s) => s.lang);
  const state = event?.state as DeserState | undefined;
  if (!state) {
    return <div style={hintStyle}>{tl(LABELS.runHint, lang)}</div>;
  }
  const highlight = new Set(event?.highlight ?? []);
  const { config, input, result } = state;
  const sinks = state.effects.filter((e) => e.kind !== 'validation');

  return (
    <div style={wrapStyle}>
      <div style={{ ...panelStyle, ...(highlight.has('config') ? activeStyle : {}) }}>
        <div style={sectionLabelStyle}>{tl(LABELS.config, lang)}</div>
        {state.channel === 'json' ? (
          config.mapper ? (
            <div style={codeStyle}>
              <span style={chipStyle}>{tl(LABELS.mapper, lang)}</span> {config.mapper}
              {config.validator && (
                <div style={subtleStyle}>
                  {tl(LABELS.validator, lang)}: {config.validator}*
                </div>
              )}
            </div>
          ) : (
            <div style={mutedStyle}>{tl(LABELS.noMapper, lang)}</div>
          )
        ) : config.filter ? (
          <div style={codeStyle}>
            <span style={chipStyle}>{tl(LABELS.filter, lang)}</span>{' '}
            <span style={chipStyle}>{tl(LABELS.styles[config.filterStyle], lang)}</span> {config.filter}
          </div>
        ) : (
          <div style={{ ...codeStyle, color: 'var(--bad)' }}>{tl(LABELS.noFilter, lang)}</div>
        )}
      </div>

      {input && (
        <div>
          <div style={sectionLabelStyle}>
            {tl(LABELS.input, lang)}
            {state.expected && (
              <>
                {' · '}
                {tl(LABELS.expects, lang)} <code>{state.expected}</code>
              </>
            )}
          </div>
          <div style={{ ...codeStyle, ...(highlight.has('input') ? activeStyle : {}) }}>
            {input.kind === 'bytes' ? (
              <>
                <div>
                  {input.size} {tl(LABELS.bytes, lang)}: <b>{input.hex}</b> …
                </div>
                <div style={subtleStyle}>{input.text}</div>
                {input.described && (
                  <div style={subtleStyle}>
                    {tl(LABELS.encodes, lang)}: {input.described}
                  </div>
                )}
              </>
            ) : (
              input.text
            )}
          </div>
        </div>
      )}

      {state.classes.length > 0 && (
        <div>
          <div style={sectionLabelStyle}>{tl(LABELS.classes, lang)}</div>
          <BoxGroup boxes={classBoxes(state.classes, highlight, lang)} />
        </div>
      )}

      {(state.channel !== 'none' || state.chain.length > 0) && input && (
        <div>
          <div style={sectionLabelStyle}>{tl(LABELS.chain, lang)}</div>
          {state.chain.length > 0 ? (
            <LinkedNodes nodes={chainNodes(state.chain, highlight, lang)} />
          ) : (
            <div style={mutedStyle}>{tl(LABELS.noChain, lang)}</div>
          )}
        </div>
      )}

      {sinks.length > 0 && (
        <div style={dangerStyle}>
          <div style={sectionLabelStyle}>{tl(LABELS.effects, lang)}</div>
          {sinks.map((effect, index) => (
            <div key={`effect-${index}`} style={{ fontFamily: 'monospace', fontSize: 12 }}>
              ⚠ {effect.text}
            </div>
          ))}
        </div>
      )}

      {result && (
        <div style={{ ...bannerStyle, ...(highlight.has('result') ? activeStyle : {}) }}>
          <span style={{ fontWeight: 600, color: statusColor(result.status, sinks.length > 0) }}>
            {tl(LABELS.statuses[result.status], lang)}
          </span>
          {result.message && <span style={subtleStyle}>{result.message}</span>}
        </div>
      )}

      <div style={{ ...statsStyle, ...(highlight.has('stats') ? activeStyle : {}) }}>
        <Stat label={tl(LABELS.statReads, lang)} value={state.stats.reads} />
        <Stat
          label={tl(LABELS.statExecuted, lang)}
          value={state.stats.executed}
          color={state.stats.executed > 0 ? 'var(--bad)' : undefined}
        />
        <Stat
          label={tl(LABELS.statBlocked, lang)}
          value={state.stats.blocked}
          color={state.stats.blocked > 0 ? 'var(--good)' : undefined}
        />
        <Stat label={tl(LABELS.statReturned, lang)} value={state.stats.returned} />
      </div>
    </div>
  );
}

function classBoxes(classes: ClassEntry[], highlight: Set<string>, lang: Lang): Box[] {
  return classes.map((entry, index) => {
    const parts = [
      tl(LABELS.roles[entry.role], lang),
      tl(LABELS.verdicts[entry.verdict], lang) + (entry.reason ? ` (${entry.reason})` : ''),
    ];
    if (entry.depth > 0) parts.push(`${tl(LABELS.depth, lang)} ${entry.depth}`);
    return {
      id: `class-${index}`,
      title: entry.count > 1 ? `${entry.name} ×${entry.count}` : entry.name,
      subtitle: parts.join(' · '),
      highlighted: highlight.has(`class:${entry.name}`) || entry.verdict === 'rejected',
      dim: entry.verdict === 'rejected',
    };
  });
}

function chainNodes(chain: ChainStep[], highlight: Set<string>, lang: Lang): LinkedNode[] {
  return chain.map((step, index) => ({
    id: `chain-${index}`,
    title: step.step,
    subtitle: tl(LABELS.roles[step.role], lang),
    highlighted: highlight.has(`chain:${step.step}`) || highlight.has(`effect:${step.step}`) || step.role === 'sink',
  }));
}

function statusColor(status: Status, sinkReached: boolean) {
  if (status === 'pending') return 'var(--accent-ink)';
  if (sinkReached) return 'var(--bad)';
  if (status === 'returned' || status === 'rejected') return 'var(--good)';
  return 'var(--bad)';
}

function Stat({ label, value, color }: { label: string; value: number; color?: string }) {
  return (
    <div style={statStyle}>
      <div style={statLabelStyle}>{label}</div>
      <div style={{ ...statValueStyle, color: color ?? 'inherit' }}>{value}</div>
    </div>
  );
}

const wrapStyle: CSSProperties = { display: 'flex', flexDirection: 'column', gap: 14 };
const panelStyle: CSSProperties = { borderRadius: 8, padding: 2 };
const bannerStyle: CSSProperties = {
  display: 'flex',
  alignItems: 'baseline',
  gap: 10,
  flexWrap: 'wrap',
  padding: '8px 12px',
  borderRadius: 8,
  background: 'var(--viz-box)',
  border: '1px solid var(--border)',
};
const dangerStyle: CSSProperties = {
  padding: '8px 12px',
  borderRadius: 8,
  border: '1px solid var(--bad)',
  background: 'var(--viz-box)',
};
const chipStyle: CSSProperties = {
  fontSize: 11,
  padding: '1px 6px',
  borderRadius: 4,
  background: 'var(--viz-badge)',
  fontFamily: 'inherit',
};
const codeStyle: CSSProperties = {
  fontFamily: 'monospace',
  fontSize: 12,
  padding: '6px 10px',
  borderRadius: 6,
  border: '1px solid var(--border)',
  background: 'var(--viz-box)',
  whiteSpace: 'pre-wrap',
  wordBreak: 'break-word',
};
const activeStyle: CSSProperties = {
  borderColor: 'var(--accent)',
  background: 'var(--viz-highlight)',
};
const subtleStyle: CSSProperties = { fontSize: 11, opacity: 0.7, wordBreak: 'break-word' };
const statsStyle: CSSProperties = { display: 'flex', gap: 18, flexWrap: 'wrap', borderRadius: 8, padding: 4 };
const statStyle: CSSProperties = { textAlign: 'center' };
const statLabelStyle: CSSProperties = { fontSize: 11, opacity: 0.6 };
const statValueStyle: CSSProperties = { fontSize: 18, fontWeight: 700, fontFamily: 'monospace' };
const sectionLabelStyle: CSSProperties = { fontSize: 11, opacity: 0.6, marginBottom: 6 };
const mutedStyle: CSSProperties = { fontSize: 12, opacity: 0.5, fontStyle: 'italic' };
const hintStyle: CSSProperties = { opacity: 0.5, fontSize: 14, padding: 16 };
