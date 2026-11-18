'use client';
import { useEffect, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { germanStatesForProfile, type User, type DateFormat, type GermanState, type TimeFormat, type WeekStart } from '@timeleaf/shared';
import { TIMEZONES, getBrowserTimezone } from '@/lib/timezones';
import { formatDate, formatTime } from '@/lib/formatting';
import { LanguageSelect } from '@/components/i18n/LanguageSelect';
import { resolveLanguage, setStoredLanguage, t, type AppLanguage } from '@/lib/i18n';

const DATE_FORMAT_OPTIONS: { value: DateFormat; labelKey: string }[] = [
  { value: 'auto',      labelKey: 'profile.date.auto' },
  { value: 'iso',       labelKey: 'profile.date.iso' },
  { value: 'eu_dot',    labelKey: 'profile.date.eu_dot' },
  { value: 'eu_slash',  labelKey: 'profile.date.eu_slash' },
  { value: 'us_slash',  labelKey: 'profile.date.us_slash' },
  { value: 'long',      labelKey: 'profile.date.long' },
];

const TIME_FORMAT_OPTIONS: { value: TimeFormat; labelKey: string }[] = [
  { value: 'auto', labelKey: 'profile.time.auto' },
  { value: 'h24',  labelKey: 'profile.time.h24' },
  { value: 'h12',  labelKey: 'profile.time.h12' },
];

const WEEK_START_OPTIONS: { value: WeekStart; labelKey: string }[] = [
  { value: 1, labelKey: 'profile.monday' },
  { value: 0, labelKey: 'profile.sunday' },
];

const GERMAN_STATE_OPTIONS: { value: GermanState; label: string }[] = [
  { value: 'BW', label: 'Baden-Württemberg' }, { value: 'BY', label: 'Bayern' },
  { value: 'BE', label: 'Berlin' }, { value: 'BB', label: 'Brandenburg' },
  { value: 'HB', label: 'Bremen' }, { value: 'HH', label: 'Hamburg' },
  { value: 'HE', label: 'Hessen' }, { value: 'MV', label: 'Mecklenburg-Vorpommern' },
  { value: 'NI', label: 'Niedersachsen' }, { value: 'NW', label: 'Nordrhein-Westfalen' },
  { value: 'RP', label: 'Rheinland-Pfalz' }, { value: 'SL', label: 'Saarland' },
  { value: 'SN', label: 'Sachsen' }, { value: 'ST', label: 'Sachsen-Anhalt' },
  { value: 'SH', label: 'Schleswig-Holstein' }, { value: 'TH', label: 'Thüringen' },
];

export function ProfileSettings() {
  const user = useAuthStore((s) => s.user);
  const setUser = useAuthStore((s) => s.setUser);
  const [language, setLanguage] = useState<AppLanguage>(resolveLanguage(user?.language));
  const [displayName, setDisplayName] = useState(user?.display_name ?? '');
  const [timezone, setTimezone] = useState(user?.timezone ?? 'UTC');
  const [useBrowserTz, setUseBrowserTz] = useState<boolean>(user?.use_browser_timezone ?? false);
  const [dateFormat, setDateFormat] = useState<DateFormat>((user?.date_format ?? 'auto') as DateFormat);
  const [timeFormat, setTimeFormat] = useState<TimeFormat>((user?.time_format ?? 'auto') as TimeFormat);
  const [weekStart, setWeekStart] = useState<WeekStart>(((user?.week_start ?? 1) as WeekStart));
  const [germanStates, setGermanStates] = useState<GermanState[]>(() => germanStatesForProfile(user ?? {}));
  const [publicHolidaysEnabled, setPublicHolidaysEnabled] = useState(user?.public_holidays_enabled ?? true);
  const [defaultEventCalendarId, setDefaultEventCalendarId] = useState(user?.default_event_calendar_id ?? '');
  const [defaultTaskCalendarId, setDefaultTaskCalendarId] = useState(user?.default_task_calendar_id ?? '');
  const [defaultMemoCalendarId, setDefaultMemoCalendarId] = useState(user?.default_memo_calendar_id ?? '');
  const [success, setSuccess] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const browserTz = getBrowserTimezone();
  const calendarsQuery = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Array<{ id: string; name: string }>>('/api/v1/calendars'),
  });
  const calendars = calendarsQuery.data?.data ?? [];
  const effectiveTz = useBrowserTz ? browserTz : timezone || 'UTC';
  const previewIso = new Date().toISOString();
  const datePreview = formatDate(previewIso, { tz: effectiveTz, dateFormat, timeFormat });
  const timePreview = formatTime(previewIso, { tz: effectiveTz, dateFormat, timeFormat });

  useEffect(() => {
    if (user) {
      setDisplayName(user.display_name ?? '');
      setTimezone(user.timezone ?? 'UTC');
      setUseBrowserTz(user.use_browser_timezone ?? false);
      setDateFormat((user.date_format ?? 'auto') as DateFormat);
      setTimeFormat((user.time_format ?? 'auto') as TimeFormat);
      setWeekStart((user.week_start ?? 1) as WeekStart);
      setGermanStates(germanStatesForProfile(user));
      setPublicHolidaysEnabled(user.public_holidays_enabled ?? true);
      setDefaultEventCalendarId(user.default_event_calendar_id);
      setDefaultTaskCalendarId(user.default_task_calendar_id);
      setDefaultMemoCalendarId(user.default_memo_calendar_id);
      setLanguage(resolveLanguage(user.language));
    }
  }, [user]);

  useEffect(() => {
    setStoredLanguage(language);
  }, [language]);

  const saveMut = useMutation({
    mutationFn: () =>
      getApiClient().patch<User>('/api/v1/users/me', {
        display_name: displayName,
        timezone,
        use_browser_timezone: useBrowserTz,
        language,
        date_format: dateFormat,
        time_format: timeFormat,
        week_start: weekStart,
        german_states: germanStates,
        public_holidays_enabled: publicHolidaysEnabled,
        default_event_calendar_id: defaultEventCalendarId,
        default_task_calendar_id: defaultTaskCalendarId,
        default_memo_calendar_id: defaultMemoCalendarId,
      }),
    onSuccess: (res) => {
      if (res.data) setUser(res.data);
      setSuccess(true);
      setError(null);
    },
    onError: () => {
      setError(t(language, 'profile.updateFailed'));
      setSuccess(false);
    },
  });

  return (
    <section className="bg-white rounded-xl shadow-sm border border-gray-200 p-6">
      <h2 className="text-lg font-semibold text-gray-800 mb-4">{t(language, 'profile.title')}</h2>

      {success && <p className="text-green-600 text-sm bg-green-50 p-2 rounded mb-3">{t(language, 'profile.updated')}</p>}
      {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{error}</p>}

      <div className="space-y-4">
        <LanguageSelect language={language} onChange={setLanguage} id="profile-language" />

        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.username')}</label>
          <input
            value={user?.username ?? ''}
            disabled
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-gray-50 text-gray-500"
          />
        </div>

        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.email')}</label>
          <input
            value={user?.email ?? ''}
            disabled
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-gray-50 text-gray-500"
            placeholder={t(language, 'profile.notSet')}
          />
        </div>

        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.displayName')}</label>
          <input
            value={displayName}
            onChange={(e) => setDisplayName(e.target.value)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          />
        </div>

        <div>
          <label className="flex items-center gap-2 text-sm font-medium text-gray-700 mb-2">
            <input
              type="checkbox"
              checked={useBrowserTz}
              onChange={(e) => setUseBrowserTz(e.target.checked)}
              className="h-4 w-4"
            />
            {t(language, 'profile.useBrowserTimezone')} ({browserTz})
          </label>
          <label className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.defaultTimezone')}</label>
          <select
            value={timezone}
            onChange={(e) => setTimezone(e.target.value)}
            disabled={useBrowserTz}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm disabled:bg-gray-50 disabled:text-gray-500"
          >
            {TIMEZONES.includes(timezone) ? null : <option value={timezone}>{timezone}</option>}
            {TIMEZONES.map((tz) => (
              <option key={tz} value={tz}>{tz}</option>
            ))}
          </select>
          <p className="mt-1 text-xs text-gray-500">
            {t(language, 'profile.timezoneHelp')}
          </p>
        </div>

        <div>
          <label htmlFor="date-format" className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.dateFormat')}</label>
          <select
            id="date-format"
            value={dateFormat}
            onChange={(e) => setDateFormat(e.target.value as DateFormat)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          >
            {DATE_FORMAT_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>{t(language, o.labelKey)}</option>
            ))}
          </select>
          <p className="mt-1 text-xs text-gray-500">{t(language, 'profile.preview')}: {datePreview}</p>
        </div>

        <div>
          <label htmlFor="time-format" className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.timeFormat')}</label>
          <select
            id="time-format"
            value={timeFormat}
            onChange={(e) => setTimeFormat(e.target.value as TimeFormat)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          >
            {TIME_FORMAT_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>{t(language, o.labelKey)}</option>
            ))}
          </select>
          <p className="mt-1 text-xs text-gray-500">{t(language, 'profile.preview')}: {timePreview}</p>
        </div>

        <div>
          <label htmlFor="week-start" className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.weekStartsOn')}</label>
          <select
            id="week-start"
            value={weekStart}
            onChange={(e) => setWeekStart(Number(e.target.value) as WeekStart)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          >
            {WEEK_START_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>{t(language, o.labelKey)}</option>
            ))}
          </select>
        </div>

        <div>
          <label className="flex items-center gap-2 text-sm font-medium text-gray-700">
            <input
              type="checkbox"
              checked={publicHolidaysEnabled}
              onChange={(event) => setPublicHolidaysEnabled(event.target.checked)}
              className="h-4 w-4"
            />
            {t(language, 'profile.showPublicHolidays')}
          </label>
          <fieldset className="mt-3" disabled={!publicHolidaysEnabled}>
            <legend className="block text-sm font-medium text-gray-700 mb-1">{t(language, 'profile.germanState')}</legend>
            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              {GERMAN_STATE_OPTIONS.map((state) => (
                <label key={state.value} className="flex items-center gap-2 text-sm text-gray-700 disabled:text-gray-400">
                  <input
                    type="checkbox"
                    value={state.value}
                    checked={germanStates.includes(state.value)}
                    onChange={(event) => setGermanStates((current) =>
                      event.target.checked
                        ? [...new Set([...current, state.value])].sort()
                        : current.filter((value) => value !== state.value)
                    )}
                    className="h-4 w-4"
                  />
                  {state.label}
                </label>
              ))}
            </div>
            {germanStates.length === 0 && (
              <p className="mt-2 text-xs text-gray-500">{t(language, 'profile.noGermanState')}</p>
            )}
          </fieldset>
        </div>

        {([
          ['profile.defaultEventCalendar', defaultEventCalendarId, setDefaultEventCalendarId],
          ['profile.defaultTaskCalendar', defaultTaskCalendarId, setDefaultTaskCalendarId],
          ['profile.defaultMemoCalendar', defaultMemoCalendarId, setDefaultMemoCalendarId],
        ] as const).map(([labelKey, value, setValue]) => (
          <div key={labelKey}>
            <label className="block text-sm font-medium text-gray-700 mb-1">{t(language, labelKey)}</label>
            <select
              value={value}
              onChange={(event) => setValue(event.target.value)}
              disabled={calendars.length === 0}
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
            >
              {calendars.map((calendar) => <option key={calendar.id} value={calendar.id}>{calendar.name}</option>)}
            </select>
          </div>
        ))}

        <button
          onClick={() => saveMut.mutate()}
          disabled={saveMut.isPending}
          className="bg-green-600 text-white px-6 py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
        >
          {saveMut.isPending ? t(language, 'profile.saving') : t(language, 'profile.saveProfile')}
        </button>
      </div>
    </section>
  );
}
