import { describe, expect, it } from '@jest/globals';
import { resolveEventAccess, type EventAccess } from '../../src/events/event-policy.js';

const base: EventAccess = {
  organizer: false, editor: false, profileManager: false, participant: false, grants: [],
};

describe('Event access policy', () => {
  it('denies access without an explicit grant', () => {
    expect(resolveEventAccess(base)).toEqual({ visibility: 'none', canEdit: false });
  });

  it('uses the highest ordinary grant without granting edit rights', () => {
    expect(resolveEventAccess({ ...base, grants: ['busy', 'full', 'title'] }))
      .toEqual({ visibility: 'full', canEdit: false });
  });

  it('caps all ordinary access paths at the event restriction', () => {
    expect(resolveEventAccess({ ...base, grants: ['full'], ceiling: 'busy' }))
      .toEqual({ visibility: 'busy', canEdit: false });
  });

  it('lets invitees see at least title and time without edit rights', () => {
    expect(resolveEventAccess({ ...base, participant: true, ceiling: 'none' }))
      .toEqual({ visibility: 'title', canEdit: false });
  });

  it('allows an explicit event exception without a general sharing grant', () => {
    expect(resolveEventAccess({ ...base, ceiling: 'title' }))
      .toEqual({ visibility: 'title', canEdit: false });
  });

  it.each(['organizer', 'editor', 'profileManager'] as const)('preserves explicit %s rights', (role) => {
    expect(resolveEventAccess({ ...base, [role]: true, ceiling: 'none' }))
      .toEqual({ visibility: 'full', canEdit: true });
  });

  it('lets an explicit read-only restriction override inherited calendar editor rights', () => {
    expect(resolveEventAccess({ ...base, editor: true, editRestricted: true, grants: ['full'] }))
      .toEqual({ visibility: 'full', canEdit: false });
  });

  it('keeps hidden details restricted when a read-only event is on an editor calendar', () => {
    expect(resolveEventAccess({ ...base, editor: true, editRestricted: true, grants: ['full'], ceiling: 'title' }))
      .toEqual({ visibility: 'title', canEdit: false });
  });
});