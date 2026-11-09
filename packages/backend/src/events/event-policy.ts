export const VISIBILITY_LEVELS = ['none', 'busy', 'title', 'full'] as const;
export type Visibility = typeof VISIBILITY_LEVELS[number];

export interface EventAccess {
  organizer: boolean;
  editor: boolean;
  profileManager: boolean;
  participant: boolean;
  grants: Visibility[];
  ceiling?: Visibility;
  editRestricted?: boolean;
}

export function resolveEventAccess(access: EventAccess) {
  const canEdit = access.organizer || access.profileManager || (access.editor && !access.editRestricted);
  if (canEdit) return { visibility: 'full' as Visibility, canEdit };
  const granted = Math.max(0, ...access.grants.map((grant) => VISIBILITY_LEVELS.indexOf(grant)),
    access.ceiling === undefined ? 0 : VISIBILITY_LEVELS.indexOf(access.ceiling));
  const capped = access.ceiling === undefined
    ? granted
    : Math.min(granted, VISIBILITY_LEVELS.indexOf(access.ceiling));
  const level = Math.max(capped, access.participant ? 2 : 0);
  return { visibility: VISIBILITY_LEVELS[level], canEdit };
}