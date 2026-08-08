'use client';

import { TaskBoard } from '@/components/TaskBoard';
import { useI18n } from '@/lib/useI18n';

export default function TasksPage() {
  const { tr } = useI18n();

  return (
    <div>
      <h1 className="text-2xl font-bold mb-4 text-gray-800">{tr('page.tasks')}</h1>
      <TaskBoard />
    </div>
  );
}
