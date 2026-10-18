import type { FastifyPluginAsync } from 'fastify';
import { z } from 'zod';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './calendar-reminders.service.js';
import { CalendarReminderSettingsSchema, ReminderSubscriptionSchema, EventReminderPreferenceSchema } from './calendar-reminders.schema.js';

const IdSchema = z.object({ id: z.string().uuid() });

export const calendarRemindersRoutes: FastifyPluginAsync = async (app) => {
  app.addHook('preHandler', authenticate);
  app.get('/api/v1/calendars/:id/reminders', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.settings(id, request.user.sub), error: null };
  });
  app.put('/api/v1/calendars/:id/reminders', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.saveSettings(id, request.user.sub, CalendarReminderSettingsSchema.parse(request.body)), error: null };
  });
  app.put('/api/v1/calendars/:id/reminders/subscription', async (request) => {
    const { id } = IdSchema.parse(request.params);
    const body = ReminderSubscriptionSchema.parse(request.body);
    return { data: await service.subscribe(id, request.user.sub, body.enabled, body.timezone), error: null };
  });
  app.get('/api/v1/events/:id/calendar-reminder', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.preference(id, request.user.sub), error: null };
  });
  app.put('/api/v1/events/:id/calendar-reminder', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.preference(id, request.user.sub, EventReminderPreferenceSchema.parse(request.body)), error: null };
  });
  app.post('/api/v1/notifications/:id/confirm', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.act(id, request.user.sub, null), error: null };
  });
  app.post('/api/v1/notifications/:id/snooze', async (request) => {
    const { id } = IdSchema.parse(request.params);
    const { until } = z.object({ until: z.string().datetime().transform((value) => new Date(value))
      .refine((value) => value.getTime() > Date.now() && value.getTime() <= Date.now() + 365 * 86_400_000) }).parse(request.body);
    return { data: await service.act(id, request.user.sub, until), error: null };
  });
};