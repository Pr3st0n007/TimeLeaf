'use client';
import {
  useReactTable,
  getCoreRowModel,
  getSortedRowModel,
  flexRender,
  createColumnHelper,
  type SortingState,
} from '@tanstack/react-table';
import { useState } from 'react';
import { taskOccurrenceKey, type Task } from '@timeleaf/shared';
import { formatDate } from "@/lib/formatting";
import { usePreferences } from "@/lib/usePreferences";
import { useI18n } from '@/lib/useI18n';

const PRIORITY_CLASSES: Record<string, string> = {
  urgent: 'bg-red-100 text-red-700',
  high: 'bg-orange-100 text-orange-700',
  medium: 'bg-yellow-100 text-yellow-700',
  low: 'bg-gray-100 text-gray-600',
};

const STATUS_CLASSES: Record<string, string> = {
  open: 'bg-blue-50 text-blue-700',
  in_progress: 'bg-yellow-50 text-yellow-700',
  done: 'bg-green-50 text-green-700',
  cancelled: 'bg-gray-100 text-gray-500',
};

interface Props {
  tasks: Task[];
  onEdit: (task: Task) => void;
}

const col = createColumnHelper<Task>();

export function TaskListView({ tasks, onEdit }: Props) {
  const prefs = usePreferences();
  const { tr } = useI18n();
  const [sorting, setSorting] = useState<SortingState>([]);

  const columns = [
    col.accessor('title', {
      header: tr('taskTable.title'),
      cell: (info) => (
        <button
          className="text-left text-sm font-medium text-gray-800 hover:text-green-700 hover:underline"
          onClick={() => onEdit(info.row.original)}
        >
          {info.getValue()}
        </button>
      ),
    }),
    col.accessor('priority', {
      header: tr('taskTable.priority'),
      cell: (info) => (
        <span className={`text-xs px-2 py-0.5 rounded-full ${PRIORITY_CLASSES[info.getValue()] ?? 'bg-gray-100 text-gray-600'}`}>
          {tr(`taskFilter.${info.getValue()}`)}
        </span>
      ),
    }),
    col.accessor('status', {
      header: tr('taskTable.status'),
      cell: (info) => {
        const val = info.getValue();
        return (
          <span className={`text-xs px-2 py-0.5 rounded-full ${STATUS_CLASSES[val] ?? 'bg-gray-100 text-gray-500'}`}>
            {tr(`status.${val}`)}
          </span>
        );
      },
    }),
    col.accessor('due_date', {
      header: tr('taskTable.dueDate'),
      cell: (info) => {
        const val = info.getValue();
        if (!val) return <span className="text-xs text-gray-400">—</span>;
        const date = new Date(val + 'T00:00:00');
        const isOverdue = date < new Date() && info.row.original.status !== 'done';
        return (
          <span className={`text-xs ${isOverdue ? 'text-red-600 font-medium' : 'text-gray-600'}`}>
            {formatDate(val, prefs)}
          </span>
        );
      },
    }),
    col.display({
      id: 'actions',
      header: '',
      cell: (info) => (
        <button
          onClick={() => onEdit(info.row.original)}
          className="text-xs text-gray-400 hover:text-gray-600 px-2 py-0.5 rounded hover:bg-gray-100"
        >
          {tr('task.edit')}
        </button>
      ),
    }),
  ];

  const table = useReactTable({
    data: tasks,
    getRowId: taskOccurrenceKey,
    columns,
    state: { sorting },
    onSortingChange: setSorting,
    getCoreRowModel: getCoreRowModel(),
    getSortedRowModel: getSortedRowModel(),
  });

  if (tasks.length === 0) {
    return (
      <div className="text-center py-12 text-gray-400 text-sm bg-white rounded-lg shadow">
        {tr('task.noTasksForFilters')}
      </div>
    );
  }

  return (
    <div className="bg-white rounded-lg shadow overflow-hidden">
      <table className="w-full text-sm">
        <thead className="bg-gray-50 border-b border-gray-200">
          {table.getHeaderGroups().map((hg) => (
            <tr key={hg.id}>
              {hg.headers.map((header) => (
                <th
                  key={header.id}
                  className="px-4 py-3 text-left text-xs font-semibold text-gray-600 uppercase tracking-wide cursor-pointer select-none hover:bg-gray-100"
                  onClick={header.column.getToggleSortingHandler()}
                >
                  <span className="flex items-center gap-1">
                    {flexRender(header.column.columnDef.header, header.getContext())}
                    {header.column.getIsSorted() === 'asc' && ' ↑'}
                    {header.column.getIsSorted() === 'desc' && ' ↓'}
                  </span>
                </th>
              ))}
            </tr>
          ))}
        </thead>
        <tbody className="divide-y divide-gray-100">
          {table.getRowModel().rows.map((row) => (
            <tr
              key={row.id}
              className="hover:bg-gray-50 cursor-pointer"
              onClick={() => onEdit(row.original)}
            >
              {row.getVisibleCells().map((cell) => (
                <td key={cell.id} className="px-4 py-3" onClick={(e) => e.stopPropagation()}>
                  {flexRender(cell.column.columnDef.cell, cell.getContext())}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
