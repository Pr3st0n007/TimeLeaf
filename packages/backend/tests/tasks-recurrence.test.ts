import { describe, expect, it } from '@jest/globals';
import { taskOccurrenceKey } from '@timeleaf/shared';
import { nextTaskOccurrence } from '../src/tasks/tasks.service.js';

describe('next recurring task', () => {
  it('advances overdue dates one by one without shifting the original rhythm', () => {
    expect(nextTaskOccurrence('FREQ=WEEKLY;INTERVAL=2', '2026-10-05', null, '2026-10-05', new Date('2026-10-22T12:00:00Z')))
      .toEqual({ dueDate: '2026-10-19', rule: expect.stringContaining('DTSTART:20261005T000000Z') });
  });

  it('preserves the original start and count when advancing the task', () => {
    const first = nextTaskOccurrence('FREQ=DAILY;COUNT=3', '2026-10-15', null, '2026-10-15', new Date('2026-10-15T12:00:00Z'));
    expect(first?.dueDate).toBe('2026-10-16');
    const second = nextTaskOccurrence(first!.rule, first!.dueDate, null, first!.dueDate, new Date('2026-10-16T12:00:00Z'));
    expect(second?.dueDate).toBe('2026-10-17');
    expect(nextTaskOccurrence(second!.rule, second!.dueDate, null, second!.dueDate, new Date('2026-10-17T12:00:00Z'))).toBeNull();
  });

  it('respects the end of the series and excluded dates', () => {
    expect(nextTaskOccurrence('FREQ=DAILY', '2026-10-15', new Date('2026-10-17T00:00:00Z'), '2026-10-17', new Date('2026-10-17T12:00:00Z'))).toBeNull();
    expect(nextTaskOccurrence('FREQ=DAILY', '2026-10-15', null, '2026-10-17', new Date('2026-10-17T12:00:00Z'), [new Date('2026-10-18T00:00:00Z')])?.dueDate).toBe('2026-10-19');
  });
});

describe('task occurrence identity', () => {
  it('keeps preview identities distinct while retaining the same mutation row id', () => {
    expect(taskOccurrenceKey({ id: 'series', due_date: '2026-10-01' }))
      .not.toBe(taskOccurrenceKey({ id: 'series', due_date: '2026-10-02' }));
  });

  it('retains the identity of a moved override', () => {
    expect(taskOccurrenceKey({ id: 'override', due_date: '2026-10-02', occurrence_due_date: '2026-10-01' }))
      .toBe('override:2026-10-01');
  });
});
