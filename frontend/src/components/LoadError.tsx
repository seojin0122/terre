// 서버 값을 받지 못했을 때: 오류 문구 + 다시 시도 버튼

export function LoadError({ message, retryLabel, onRetry }: { message: string; retryLabel: string; onRetry: () => void }) {
  return (
    <div className="load-error" role="alert">
      <p className="form-error">{message}</p>
      <button type="button" className="btn" onClick={onRetry}>{retryLabel}</button>
    </div>
  );
}
