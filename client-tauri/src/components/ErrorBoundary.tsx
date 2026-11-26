import React from 'react';

export class ErrorBoundary extends React.Component<
  { children: React.ReactNode },
  { error: Error | null }
> {
  state = { error: null };

  static getDerivedStateFromError(error: Error) {
    return { error };
  }

  componentDidCatch(error: Error, errorInfo: React.ErrorInfo) {
    console.error('ErrorBoundary caught an error:', error, errorInfo);
  }

  render() {
    if (this.state.error) {
      return (
        <div className="p-4 text-sm text-red-600 bg-red-50 h-screen overflow-auto">
          <p className="font-bold">Lỗi giao diện (UI Crash):</p>
          <pre className="mt-2 whitespace-pre-wrap">{(this.state.error as Error).message}</pre>
          <button
            className="mt-4 px-3 py-1 bg-red-600 text-white rounded cursor-pointer"
            onClick={() => window.location.reload()}
          >
            Tải lại trang
          </button>
        </div>
      );
    }
    return this.props.children;
  }
}
