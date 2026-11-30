import { describe, expect, it } from '@jest/globals';
import { notificationPushTags } from '../../src/notifications/notification-target.js';
import { notificationCategory } from '../../src/notifications/notifications.service.js';

describe('notificationPushTags', () => {
  it('includes scoped target and known event occurrence metadata', () => {
    const tags = notificationPushTags({
      id: '5c3a5da4-a877-4702-bb31-08dc02facf3a',
      user_id: 'a849ee81-5bc6-4f90-b60f-cdfbd452a1e2',
      reference_type: 'event',
      reference_id: '1cbd137c-0056-462f-8fdb-9d8d13796e67',
      type: 'reminder',
      occurrence_start: new Date('2026-11-17T09:30:00.000Z'),
    });

    expect(tags).toEqual([
      'notification:5c3a5da4-a877-4702-bb31-08dc02facf3a',
      'account:a849ee81-5bc6-4f90-b60f-cdfbd452a1e2',
      'type:reminder',
      'target:event',
      'event:1cbd137c-0056-462f-8fdb-9d8d13796e67',
      'occurrence:2026-11-17T09:30:00.000Z',
    ]);
  });

  it('includes the invite identity without fabricating a target for incomplete notifications', () => {
    expect(notificationPushTags({
      user_id: 'a849ee81-5bc6-4f90-b60f-cdfbd452a1e2',
      reference_type: 'calendar',
      reference_id: '1cbd137c-0056-462f-8fdb-9d8d13796e67',
      type: 'invite',
      payload: { member_id: '5c3a5da4-a877-4702-bb31-08dc02facf3a' },
    })).toEqual([
      'account:a849ee81-5bc6-4f90-b60f-cdfbd452a1e2',
      'type:invite',
      'target:calendar',
      'calendar:1cbd137c-0056-462f-8fdb-9d8d13796e67',
      'invite:5c3a5da4-a877-4702-bb31-08dc02facf3a',
    ]);

    expect(notificationPushTags({
      user_id: 'invalid',
      reference_type: 'event',
      reference_id: '../secret',
      type: 'push',
      payload: { occurrence_start: 'not-a-date' },
    })).toEqual(['type:push']);
  });
});

describe('reminder trigger tag', () => {
  const base = {
    user_id: 'a849ee81-5bc6-4f90-b60f-cdfbd452a1e2',
    reference_type: 'task',
    reference_id: '1cbd137c-0056-462f-8fdb-9d8d13796e67',
    trigger_at: new Date('2026-11-17T09:25:00.000Z'),
  };

  it('identifies a per-item reminder by its scheduled trigger instant', () => {
    expect(notificationPushTags({ ...base, type: 'reminder', payload: { offset_min: 5 } }))
      .toContain('trigger:2026-11-17T09:25:00.000Z');
  });

  it('is omitted for calendar reminders and non-reminder notifications', () => {
    expect(notificationPushTags({ ...base, type: 'reminder', payload: {} })
      .some((tag) => tag.startsWith('trigger:'))).toBe(false);
    expect(notificationPushTags({ ...base, type: 'task_assignment', payload: { offset_min: 5 } })
      .some((tag) => tag.startsWith('trigger:'))).toBe(false);
  });
});

describe('notificationCategory', () => {
  it.each([
    ['new_event', 'new_event'],
    ['event_invite', 'new_event'],
    ['event_update', 'event_update'],
    ['update', 'event_update'],
    ['calendar_invite', 'calendar_invite'],
    ['invite', 'calendar_invite'],
    ['reminder', 'reminder'],
    ['task_assignment', 'task_assignment'],
    ['event_activity', 'event_activity'],
    ['comment', 'event_activity'],
    ['reaction', 'event_activity'],
    ['calendar_membership', 'calendar_membership'],
    ['event_unavailable', 'calendar_membership'],
  ])('maps %s to %s', (type, category) => {
    expect(notificationCategory(type)).toBe(category);
  });
});
