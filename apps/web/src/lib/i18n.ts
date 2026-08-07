export const APP_LANGUAGE_STORAGE_KEY = 'timeleaf.ui_language';

export const SUPPORTED_LANGUAGES = ['en', 'de', 'es'] as const;
export type AppLanguage = (typeof SUPPORTED_LANGUAGES)[number];

const LANGUAGE_TO_LOCALE: Record<AppLanguage, string> = {
  en: 'en-US',
  de: 'de-DE',
  es: 'es-ES',
};

const TRANSLATIONS: Record<AppLanguage, Record<string, string>> = {
  en: {
    'language.label': 'Language',
    'language.en': 'English',
    'language.de': 'German',
    'language.es': 'Spanish',

    'login.title': 'Sign in to TimeLeaf',
    'login.username': 'Username',
    'login.password': 'Password',
    'login.signingIn': 'Signing in...',
    'login.signIn': 'Sign In',
    'login.noAccount': 'No account?',
    'login.register': 'Register',
    'login.needAccess': 'Need access? Ask an admin to add your account.',
    'login.networkError': 'Network error. Please try again.',

    'register.title': 'Create your account',
    'register.selfRegistrationDisabledBanner': 'Self-registration is disabled. Ask an admin to create your account in Settings.',
    'register.username': 'Username',
    'register.displayName': 'Display Name',
    'register.emailOptional': 'Email (optional)',
    'register.password': 'Password',
    'register.networkError': 'Network error. Please try again.',
    'register.selfRegistrationDisabledError': 'Self-registration is disabled. Ask an admin to create your account.',
    'register.creatingAccount': 'Creating account...',
    'register.register': 'Register',
    'register.haveAccount': 'Have an account?',
    'register.signIn': 'Sign in',

    'setup.title': 'Initial TimeLeaf Setup',
    'setup.description': 'Create the first admin account and default calendar. This can only be done once.',
    'setup.adminUsername': 'Admin username',
    'setup.adminDisplayName': 'Admin display name',
    'setup.adminEmail': 'Admin email (optional)',
    'setup.adminPassword': 'Admin password',
    'setup.timezone': 'Timezone',
    'setup.calendarName': 'Initial calendar name',
    'setup.calendarColor': 'Initial calendar color',
    'setup.allowSelfRegistration': 'Allow users to self-register after setup (can be changed later in Admin Settings).',
    'setup.settingUp': 'Setting up...',
    'setup.complete': 'Complete setup',
    'setup.networkError': 'Network error. Please try again.',

    'profile.title': 'Profile',
    'profile.updated': 'Profile updated',
    'profile.updateFailed': 'Failed to update profile',
    'profile.username': 'Username',
    'profile.email': 'Email',
    'profile.notSet': 'Not set',
    'profile.displayName': 'Display name',
    'profile.useBrowserTimezone': 'Use browser timezone',
    'profile.defaultTimezone': 'Default timezone',
    'profile.timezoneHelp': 'All event times are stored in UTC and shown in your effective timezone.',
    'profile.dateFormat': 'Date format',
    'profile.timeFormat': 'Time format',
    'profile.preview': 'Preview',
    'profile.weekStartsOn': 'Week starts on',
    'profile.monday': 'Monday',
    'profile.sunday': 'Sunday',
    'profile.saveProfile': 'Save profile',
    'profile.saving': 'Saving...',
    'profile.date.auto': 'Auto (browser locale)',
    'profile.date.iso': 'ISO (2026-04-28)',
    'profile.date.eu_dot': 'European (28.04.2026)',
    'profile.date.eu_slash': 'European (28/04/2026)',
    'profile.date.us_slash': 'US (04/28/2026)',
    'profile.date.long': 'Long (April 28, 2026)',
    'profile.time.auto': 'Auto (browser locale)',
    'profile.time.h24': '24-hour (14:30)',
    'profile.time.h12': '12-hour (2:30 PM)',
  },
  de: {
    'language.label': 'Sprache',
    'language.en': 'Englisch',
    'language.de': 'Deutsch',
    'language.es': 'Spanisch',

    'login.title': 'Bei TimeLeaf anmelden',
    'login.username': 'Benutzername',
    'login.password': 'Passwort',
    'login.signingIn': 'Anmeldung läuft...',
    'login.signIn': 'Anmelden',
    'login.noAccount': 'Noch kein Konto?',
    'login.register': 'Registrieren',
    'login.needAccess': 'Benötigst du Zugriff? Bitte einen Admin, dein Konto anzulegen.',
    'login.networkError': 'Netzwerkfehler. Bitte versuche es erneut.',

    'register.title': 'Konto erstellen',
    'register.selfRegistrationDisabledBanner': 'Die Selbstregistrierung ist deaktiviert. Bitte einen Admin, dein Konto in den Einstellungen anzulegen.',
    'register.username': 'Benutzername',
    'register.displayName': 'Anzeigename',
    'register.emailOptional': 'E-Mail (optional)',
    'register.password': 'Passwort',
    'register.networkError': 'Netzwerkfehler. Bitte versuche es erneut.',
    'register.selfRegistrationDisabledError': 'Die Selbstregistrierung ist deaktiviert. Bitte einen Admin, dein Konto anzulegen.',
    'register.creatingAccount': 'Konto wird erstellt...',
    'register.register': 'Registrieren',
    'register.haveAccount': 'Du hast bereits ein Konto?',
    'register.signIn': 'Anmelden',

    'setup.title': 'Ersteinrichtung von TimeLeaf',
    'setup.description': 'Erstelle das erste Admin-Konto und den Standardkalender. Das ist nur einmal möglich.',
    'setup.adminUsername': 'Admin-Benutzername',
    'setup.adminDisplayName': 'Admin-Anzeigename',
    'setup.adminEmail': 'Admin-E-Mail (optional)',
    'setup.adminPassword': 'Admin-Passwort',
    'setup.timezone': 'Zeitzone',
    'setup.calendarName': 'Name des ersten Kalenders',
    'setup.calendarColor': 'Farbe des ersten Kalenders',
    'setup.allowSelfRegistration': 'Benutzern die Selbstregistrierung nach der Einrichtung erlauben (später in den Admin-Einstellungen änderbar).',
    'setup.settingUp': 'Einrichtung läuft...',
    'setup.complete': 'Einrichtung abschließen',
    'setup.networkError': 'Netzwerkfehler. Bitte versuche es erneut.',

    'profile.title': 'Profil',
    'profile.updated': 'Profil aktualisiert',
    'profile.updateFailed': 'Profil konnte nicht aktualisiert werden',
    'profile.username': 'Benutzername',
    'profile.email': 'E-Mail',
    'profile.notSet': 'Nicht gesetzt',
    'profile.displayName': 'Anzeigename',
    'profile.useBrowserTimezone': 'Browser-Zeitzone verwenden',
    'profile.defaultTimezone': 'Standard-Zeitzone',
    'profile.timezoneHelp': 'Alle Ereigniszeiten werden in UTC gespeichert und in deiner effektiven Zeitzone angezeigt.',
    'profile.dateFormat': 'Datumsformat',
    'profile.timeFormat': 'Uhrzeitformat',
    'profile.preview': 'Vorschau',
    'profile.weekStartsOn': 'Wochenbeginn',
    'profile.monday': 'Montag',
    'profile.sunday': 'Sonntag',
    'profile.saveProfile': 'Profil speichern',
    'profile.saving': 'Speichern...',
    'profile.date.auto': 'Automatisch (Browser-Sprache)',
    'profile.date.iso': 'ISO (2026-04-28)',
    'profile.date.eu_dot': 'Europäisch (28.04.2026)',
    'profile.date.eu_slash': 'Europäisch (28/04/2026)',
    'profile.date.us_slash': 'US (04/28/2026)',
    'profile.date.long': 'Lang (28. April 2026)',
    'profile.time.auto': 'Automatisch (Browser-Sprache)',
    'profile.time.h24': '24-Stunden (14:30)',
    'profile.time.h12': '12-Stunden (2:30 PM)',
  },
  es: {
    'language.label': 'Idioma',
    'language.en': 'Inglés',
    'language.de': 'Alemán',
    'language.es': 'Español',

    'login.title': 'Inicia sesión en TimeLeaf',
    'login.username': 'Nombre de usuario',
    'login.password': 'Contraseña',
    'login.signingIn': 'Iniciando sesión...',
    'login.signIn': 'Iniciar sesión',
    'login.noAccount': '¿No tienes cuenta?',
    'login.register': 'Regístrate',
    'login.needAccess': '¿Necesitas acceso? Pide a un administrador que cree tu cuenta.',
    'login.networkError': 'Error de red. Inténtalo de nuevo.',

    'register.title': 'Crea tu cuenta',
    'register.selfRegistrationDisabledBanner': 'El autorregistro está desactivado. Pide a un administrador que cree tu cuenta en Ajustes.',
    'register.username': 'Nombre de usuario',
    'register.displayName': 'Nombre para mostrar',
    'register.emailOptional': 'Correo (opcional)',
    'register.password': 'Contraseña',
    'register.networkError': 'Error de red. Inténtalo de nuevo.',
    'register.selfRegistrationDisabledError': 'El autorregistro está desactivado. Pide a un administrador que cree tu cuenta.',
    'register.creatingAccount': 'Creando cuenta...',
    'register.register': 'Regístrate',
    'register.haveAccount': '¿Ya tienes cuenta?',
    'register.signIn': 'Inicia sesión',

    'setup.title': 'Configuración inicial de TimeLeaf',
    'setup.description': 'Crea la primera cuenta de administrador y el calendario predeterminado. Esto solo puede hacerse una vez.',
    'setup.adminUsername': 'Usuario administrador',
    'setup.adminDisplayName': 'Nombre para mostrar del administrador',
    'setup.adminEmail': 'Correo del administrador (opcional)',
    'setup.adminPassword': 'Contraseña del administrador',
    'setup.timezone': 'Zona horaria',
    'setup.calendarName': 'Nombre del calendario inicial',
    'setup.calendarColor': 'Color del calendario inicial',
    'setup.allowSelfRegistration': 'Permitir que los usuarios se autorregistren después de la configuración (se puede cambiar luego en Ajustes de administrador).',
    'setup.settingUp': 'Configurando...',
    'setup.complete': 'Completar configuración',
    'setup.networkError': 'Error de red. Inténtalo de nuevo.',

    'profile.title': 'Perfil',
    'profile.updated': 'Perfil actualizado',
    'profile.updateFailed': 'No se pudo actualizar el perfil',
    'profile.username': 'Nombre de usuario',
    'profile.email': 'Correo',
    'profile.notSet': 'No configurado',
    'profile.displayName': 'Nombre para mostrar',
    'profile.useBrowserTimezone': 'Usar zona horaria del navegador',
    'profile.defaultTimezone': 'Zona horaria predeterminada',
    'profile.timezoneHelp': 'Todas las horas de eventos se guardan en UTC y se muestran en tu zona horaria efectiva.',
    'profile.dateFormat': 'Formato de fecha',
    'profile.timeFormat': 'Formato de hora',
    'profile.preview': 'Vista previa',
    'profile.weekStartsOn': 'La semana empieza en',
    'profile.monday': 'Lunes',
    'profile.sunday': 'Domingo',
    'profile.saveProfile': 'Guardar perfil',
    'profile.saving': 'Guardando...',
    'profile.date.auto': 'Automático (idioma del navegador)',
    'profile.date.iso': 'ISO (2026-04-28)',
    'profile.date.eu_dot': 'Europeo (28.04.2026)',
    'profile.date.eu_slash': 'Europeo (28/04/2026)',
    'profile.date.us_slash': 'EE. UU. (04/28/2026)',
    'profile.date.long': 'Largo (28 de abril de 2026)',
    'profile.time.auto': 'Automático (idioma del navegador)',
    'profile.time.h24': '24 horas (14:30)',
    'profile.time.h12': '12 horas (2:30 PM)',
  },
};

export function isAppLanguage(value: string | null | undefined): value is AppLanguage {
  return value === 'en' || value === 'de' || value === 'es';
}

export function toLocaleFromLanguage(language: string | null | undefined): string {
  if (isAppLanguage(language)) {
    return LANGUAGE_TO_LOCALE[language];
  }
  return LANGUAGE_TO_LOCALE.en;
}

export function detectBrowserLanguage(): AppLanguage {
  if (typeof navigator === 'undefined') {
    return 'en';
  }
  const lower = navigator.language.toLowerCase();
  if (lower.startsWith('de')) {
    return 'de';
  }
  if (lower.startsWith('es')) {
    return 'es';
  }
  return 'en';
}

export function getStoredLanguage(): AppLanguage | null {
  if (typeof window === 'undefined') {
    return null;
  }
  const value = window.localStorage.getItem(APP_LANGUAGE_STORAGE_KEY);
  return isAppLanguage(value) ? value : null;
}

export function setStoredLanguage(language: AppLanguage): void {
  if (typeof window === 'undefined') {
    return;
  }
  window.localStorage.setItem(APP_LANGUAGE_STORAGE_KEY, language);
}

export function resolveLanguage(preferred?: string | null): AppLanguage {
  if (isAppLanguage(preferred)) {
    return preferred;
  }
  return getStoredLanguage() ?? detectBrowserLanguage();
}

export function t(language: AppLanguage, key: string): string {
  return TRANSLATIONS[language][key] ?? TRANSLATIONS.en[key] ?? key;
}
