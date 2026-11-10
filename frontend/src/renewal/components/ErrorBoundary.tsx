// 화면 코드에서 예상하지 못한 오류가 나면 흰 화면 대신 안내를 보여 준다

import { Component, type ErrorInfo, type ReactNode } from 'react';

export class ErrorBoundary extends Component<{ children: ReactNode }, { failed: boolean }> {
  state = { failed: false };

  static getDerivedStateFromError() {
    return { failed: true };
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    console.error('화면 오류', error, info.componentStack);
  }

  render() {
    if (!this.state.failed) return this.props.children;
    return (
      <div className="crash" role="alert">
        <h1>화면을 표시하지 못했습니다</h1>
        <p>화면을 새로고침한 뒤 다시 시도하세요.</p>
        <button className="primary sm" onClick={() => location.reload()}>화면 새로고침</button>
      </div>
    );
  }
}
