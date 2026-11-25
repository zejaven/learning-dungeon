import type { Lang, Localized } from './i18n';

/**
 * Subject areas ("domains") the app can teach. Each topic declares its domain
 * via `domainId` in topic.yaml (absent = 'java' for backward compatibility);
 * the home screen shows one domain at a time. The static question CATALOG in
 * catalog.ts belongs to the 'java' domain; other domains build their category
 * tree purely from their topics' categoryId/categoryName.
 */
export interface Domain {
  id: string;
  /** App title shown in the header while this domain is active. */
  title: Localized;
  icon: string;
  /**
   * The language answers in this domain are SPOKEN in, when it is not the UI
   * language: `me` rehearses interview answers in English whatever language the
   * app is read in. Voice input picks its Whisper model by language, so without
   * this an English answer under a Russian UI goes to the Russian model.
   */
  answerLang?: Lang;
  /**
   * Boss Fight answers are graded as SPEECH: a recording replaces the answer
   * instead of being inserted, its timing (length, pauses) goes to the grader,
   * and an answer with no recording behind it is capped below the pass mark.
   */
  spoken?: boolean;
}

export const DOMAINS: Domain[] = [
  {
    id: 'java',
    title: { en: 'Java Interview Dungeon', ru: 'Java Interview Dungeon' },
    icon: '🗡️',
  },
  {
    id: 'ndm',
    title: { en: 'Network Design & Management', ru: 'Проектирование и управление сетями' },
    icon: '🌐',
  },
  {
    id: 'qa',
    title: { en: 'QA Interview Prep', ru: 'Подготовка к собеседованию QA' },
    icon: '🐛',
  },
  {
    // Private: topics live in topics-private/, outside Git (see AGENTS.md).
    id: 'me',
    title: { en: 'About Me', ru: 'О себе' },
    icon: '🙋',
    answerLang: 'en',
    spoken: true,
  },
  {
    // Private like `me`: which employers the user interviews with stays out of Git.
    // Topics are written from a company brief the Job Search App sends (see AGENTS.md).
    id: 'company',
    title: { en: 'Companies', ru: 'Компании' },
    icon: '🏢',
    answerLang: 'en',
  },
];

export const DEFAULT_DOMAIN = 'java';

export function domainById(id: string): Domain {
  return DOMAINS.find((d) => d.id === id) ?? DOMAINS[0];
}

/** Domain of a topic; legacy topics without the field belong to 'java'. */
export function domainOf(topic: { domainId?: string }): string {
  return topic.domainId || DEFAULT_DOMAIN;
}
