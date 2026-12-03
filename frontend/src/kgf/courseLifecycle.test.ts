import { describe, expect, it } from 'vitest';
import { courseLifecycleActions } from './courseLifecycle';

describe('courseLifecycleActions', () => {
  it('keeps published courses recoverable and exposes only offline', () => {
    expect(courseLifecycleActions('published')).toEqual(['offline']);
  });

  it('allows an offline course to be restored or deleted', () => {
    expect(courseLifecycleActions('offline')).toEqual(['online', 'delete']);
  });

  it('allows deleting review and failed drafts', () => {
    expect(courseLifecycleActions('review')).toEqual(['delete']);
    expect(courseLifecycleActions('failed')).toEqual(['delete']);
  });

  it('does not expose destructive actions while work is running', () => {
    expect(courseLifecycleActions('generating')).toEqual([]);
    expect(courseLifecycleActions('publishing')).toEqual([]);
  });
});
