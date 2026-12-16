import { useEffect, useState } from 'react';
import type { TopicView } from './topicView';

/**
 * Minimal hash-based router. The URL hash is the single source of truth for
 * navigation, so a refresh restores the selected question and screen, exiting
 * practice returns to that question, and (later) cross-links are just routes.
 *
 * Routes:
 *   #/                  landing: home with the roadmap in the detail panel (where the domain has one)
 *   #/roadmap/<module>  the same, with that module opened in the question tree
 *   #/tree              home, nothing selected (on a phone: the tree instead of the map)
 *   #/q/<id>            home, question <id> selected, in the view picked last (lesson / theory / cheat)
 *   #/q/<id>/lesson     home, question <id> selected, its lesson (theory when it has none)
 *   #/q/<id>/theory     home, question <id> selected, reference theory forced open
 *   #/q/<id>/practice   workspace (practice) for that question's topic
 *   #/q/<id>/cheat      home, question <id> selected, its cheat sheet open
 *   #/review            global review over answered practice exercises
 *   #/cheats/company/<companyKey>         the cheat sheets of what one employer's vacancies picked
 *   #/cheats/group/<domainId>/<groupId>   the cheat sheets of one roadmap module or category
 *   #/fit/<caseId>      home with the company-fit workshop open on that case (the Job Search App links here)
 *
 * <id> is a catalog entry id (e.g. `java-collections-7`) or a topic id
 * (e.g. `inbox-pattern`); resolution to a catalog entry happens in catalog.ts.
 */

export type View = 'home' | 'workspace' | 'review' | 'cheats';

/** The topics a cheat-sheet reading run covers. */
export type CheatList =
  | { kind: 'company'; key: string }
  | { kind: 'group'; domainId: string; groupId: string };

export interface Route {
  view: View;
  id: string | null;
  /**
   * The view of the topic: 'lesson' (the micro-actions lesson, or the theory when there is none),
   * 'theory' (the reference explanation), 'cheat' (the cheat sheet). Null on a plain `#/q/<id>`:
   * the home screen then opens the view picked last (`topicView.ts`).
   */
  sub: TopicView | null;
  /** A roadmap route (`#/`, `#/roadmap/...`); on a phone it shows the map rather than the tree. */
  map: boolean;
  /**
   * The roadmap module picked on the map, opened in the tree. Not kept in `id`: App selects a topic
   * from `id`, and a module is not a question.
   */
  moduleId: string | null;
  /** `view: 'cheats'` only: which topics to read. */
  cheats: CheatList | null;
  /** The company-fit case to open the workshop on (`#/fit/<caseId>`). */
  fit: string | null;
}

export function parseHash(hash: string): Route {
  const parts = hash.replace(/^#/, '').split('/').filter(Boolean); // ['q','<id>','practice']
  const none = { id: null, sub: null, map: false, moduleId: null, cheats: null, fit: null };
  const dec = (s: string) => decodeURIComponent(s);
  if (parts[0] === 'cheats') {
    if (parts[1] === 'company' && parts[2]) return { ...none, view: 'cheats', cheats: { kind: 'company', key: dec(parts[2]) } };
    if (parts[1] === 'group' && parts[2] && parts[3]) {
      return { ...none, view: 'cheats', cheats: { kind: 'group', domainId: dec(parts[2]), groupId: dec(parts[3]) } };
    }
    return { ...none, view: 'home', map: true };
  }
  if (parts[0] === 'fit' && parts[1]) {
    return { ...none, view: 'home', fit: dec(parts[1]) };
  }
  if (parts[0] === 'review') {
    return { ...none, view: 'review' };
  }
  if (parts[0] === 'tree') {
    return { ...none, view: 'home' };
  }
  if (parts[0] === 'roadmap') {
    return { ...none, view: 'home', map: true, moduleId: parts[1] ? decodeURIComponent(parts[1]) : null };
  }
  if (parts[0] === 'q' && parts[1]) {
    const id = decodeURIComponent(parts[1]);
    if (parts[2] === 'practice') return { ...none, view: 'workspace', id };
    const sub = parts[2] === 'lesson' || parts[2] === 'theory' || parts[2] === 'cheat' ? parts[2] : null;
    return { ...none, view: 'home', id, sub };
  }
  return { ...none, view: 'home', map: true };
}

export function routeForQuestion(id: string): string {
  return `/q/${encodeURIComponent(id)}`;
}

export function routeForLesson(id: string): string {
  return `/q/${encodeURIComponent(id)}/lesson`;
}

export function routeForTheory(id: string): string {
  return `/q/${encodeURIComponent(id)}/theory`;
}

export function routeForPractice(id: string): string {
  return `/q/${encodeURIComponent(id)}/practice`;
}

export function routeForCheat(id: string): string {
  return `/q/${encodeURIComponent(id)}/cheat`;
}

export function routeForCheatList(list: CheatList): string {
  return list.kind === 'company'
    ? `/cheats/company/${encodeURIComponent(list.key)}`
    : `/cheats/group/${encodeURIComponent(list.domainId)}/${encodeURIComponent(list.groupId)}`;
}

export function routeForReview(): string {
  return '/review';
}

export function routeForRoadmap(moduleId?: string): string {
  return moduleId ? `/roadmap/${encodeURIComponent(moduleId)}` : '/';
}

export function routeForTree(): string {
  return '/tree';
}

/** Navigates by setting the hash; a no-op if already there (avoids history spam). */
export function navigate(path: string): void {
  const clean = path.startsWith('#') ? path.slice(1) : path;
  if (`#${clean}` === window.location.hash) return;
  window.location.hash = clean;
}

/** Subscribes a component to the current parsed route. */
export function useRoute(): Route {
  const [route, setRoute] = useState<Route>(() => parseHash(window.location.hash));
  useEffect(() => {
    const onChange = () => setRoute(parseHash(window.location.hash));
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);
  return route;
}
