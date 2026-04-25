import { TaskBoard } from '@/components/TaskBoard';

export default function TasksPage() {
  return (
    <div>
      <h1 className="text-2xl font-bold mb-4 text-gray-800">Tasks</h1>
      <TaskBoard />
    </div>
  );
}
