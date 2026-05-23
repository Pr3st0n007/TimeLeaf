'use client';

interface ConflictDialogProps {
  yourChanges: Record<string, unknown>;
  serverState: Record<string, unknown>;
  onAcceptServer: () => void;
  onKeepYours: () => void;
  onClose: () => void;
}

export function ConflictDialog({ yourChanges, serverState, onAcceptServer, onKeepYours, onClose }: ConflictDialogProps) {
  return (
    <div className="fixed inset-0 bg-black bg-opacity-50 z-50 overflow-y-auto">
      <div className="flex min-h-full items-center justify-center p-4">
        <div className="bg-white rounded-lg shadow-xl p-6 max-w-2xl w-full my-4">
        <h2 className="text-xl font-bold text-gray-900 mb-2">⚠️ Conflict Detected</h2>
        <p className="text-gray-600 mb-4">
          This item was modified by someone else while you were editing it. Please choose how to resolve the conflict.
        </p>
        <div className="grid grid-cols-2 gap-4 mb-6">
          <div className="border rounded p-3 bg-blue-50">
            <h3 className="font-semibold text-blue-800 mb-2">Your Changes</h3>
            <pre className="text-xs text-blue-900 whitespace-pre-wrap overflow-auto max-h-40">
              {JSON.stringify(yourChanges, null, 2)}
            </pre>
          </div>
          <div className="border rounded p-3 bg-green-50">
            <h3 className="font-semibold text-green-800 mb-2">Current Server State</h3>
            <pre className="text-xs text-green-900 whitespace-pre-wrap overflow-auto max-h-40">
              {JSON.stringify(serverState, null, 2)}
            </pre>
          </div>
        </div>
        <div className="flex gap-3 justify-end">
          <button
            onClick={onClose}
            className="px-4 py-2 border border-gray-300 rounded text-gray-700 hover:bg-gray-50"
          >
            Cancel
          </button>
          <button
            onClick={onAcceptServer}
            className="px-4 py-2 bg-green-600 text-white rounded hover:bg-green-700"
          >
            Accept Server Version
          </button>
          <button
            onClick={onKeepYours}
            className="px-4 py-2 bg-blue-600 text-white rounded hover:bg-blue-700"
          >
            Keep My Changes
          </button>
        </div>
        </div>
      </div>
    </div>
  );
}
