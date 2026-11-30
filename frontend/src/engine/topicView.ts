/**
 * The topic view picked last (lesson, reference theory or cheat sheet). Moving to another topic
 * keeps it, so the learner can walk the tree reading cheat sheets without reopening one each time.
 * A per-browser convenience: localStorage, and the lesson when it is unreadable.
 */
export type TopicView = 'lesson' | 'theory' | 'cheat';

const KEY = 'topicView';

export function loadTopicView(): TopicView {
  try {
    const v = localStorage.getItem(KEY);
    return v === 'theory' || v === 'cheat' ? v : 'lesson';
  } catch {
    return 'lesson';
  }
}

export function saveTopicView(view: TopicView): void {
  try {
    localStorage.setItem(KEY, view);
  } catch {
    // Not remembered; the next topic opens on its lesson.
  }
}
