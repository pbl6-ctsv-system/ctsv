import { useLayoutEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { DEMO_ACCOUNTS, DEMO_PASSWORD } from './demoAccounts.ts';

export function LoginPage({
  signIn,
  busy,
  error,
}: {
  signIn: (username: string, password: string) => Promise<void>;
  busy: boolean;
  error: string;
}) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [usernameError, setUsernameError] = useState('');
  const [passwordError, setPasswordError] = useState('');
  const [visible, setVisible] = useState(false);
  const [help, setHelp] = useState(false);
  const [showAccounts, setShowAccounts] = useState(false);
  const [status, setStatus] = useState('');

  useLayoutEffect(() => {
    document.body.classList.add('entry-portal', 'portal-flat');
    document.title = 'Đăng nhập · Cổng Công tác Sinh viên | DUT';
    return () => {
      document.body.classList.remove('entry-portal', 'portal-flat');
    };
  }, []);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setStatus('');
    const missingUser = !username.trim();
    const missingPassword = !password;
    setUsernameError(missingUser ? 'Vui lòng nhập tài khoản.' : '');
    setPasswordError(missingPassword ? 'Vui lòng nhập mật khẩu.' : '');
    if (missingUser || missingPassword) {
      (
        event.currentTarget.elements.namedItem(
          missingUser ? 'username' : 'password',
        ) as HTMLInputElement | null
      )?.focus();
      return;
    }
    void signIn(username, password);
  }

  const displayStatus = status || error;
  const isAuthError = Boolean(!status && error);

  return (
    <>
      <a className="skip-link" href="#login-heading">
        Đến phần đăng nhập
      </a>
      <header className="entry-header">
        <div className="brand">
          <img
            id="dutLogo"
            src="/ui/assets/images/dut-logo.png"
            width="48"
            height="48"
            alt=""
          />
          <div>
            <strong>Trường Đại học Bách khoa – Đại học Đà Nẵng</strong>
            <small>University of Science and Technology · DUT</small>
          </div>
        </div>
      </header>

      <main className="login-view">
        <aside className="hero" aria-labelledby="portal-heading">
          <div className="hero-title">
            <span className="hero-eyebrow">CỔNG THÔNG TIN</span>
            <h1 id="portal-heading">
              Công tác
              <br /> Sinh viên.
            </h1>
            <p>Thông tin, chính sách và hoạt động dành cho sinh viên DUT.</p>
            <ul className="hero-topics" aria-label="Nội dung hệ thống">
              <li>Miễn giảm học phí</li>
              <li>Điểm rèn luyện</li>
              <li>Học bổng</li>
              <li>Sinh hoạt chủ nhiệm</li>
            </ul>
          </div>
        </aside>

        <section className="panel" aria-labelledby="login-heading">
          <div className="login-stack">
            <form
              className="card"
              id="loginForm"
              onSubmit={submit}
              method="post"
              noValidate
              aria-labelledby="login-heading"
            >
              <h2 id="login-heading" tabIndex={-1}>
                Đăng nhập
              </h2>
              <p className="entry-lead">Chọn một trong hai cách bên dưới.</p>

              <button
                className="office-button"
                id="officeLogin"
                onClick={() =>
                  setStatus(
                    'Đăng nhập Office 365 chưa khả dụng trong bản trải nghiệm này.',
                  )
                }
                type="button"
              >
                <span className="microsoft-mark" aria-hidden="true">
                  <svg width="22" height="22" viewBox="0 0 21 21">
                    <path fill="#f25022" d="M0 0h10v10H0z" />
                    <path fill="#7fba00" d="M11 0h10v10H11z" />
                    <path fill="#00a4ef" d="M0 11h10v10H0z" />
                    <path fill="#ffb900" d="M11 11h10v10H11z" />
                  </svg>
                </span>
                <span className="office-label">Đăng nhập với Office 365</span>
                <span className="recommended">Khuyên dùng</span>
              </button>

              <div className="login-divider">
                <span>Hoặc dùng tài khoản CTSV</span>
              </div>

              <div className="login-field">
                <label htmlFor="username">Tài khoản</label>
                <div className="input-wrap">
                  <input
                    id="username"
                    value={username}
                    onChange={(event) => {
                      setUsername(event.target.value);
                      setUsernameError('');
                      setStatus('');
                    }}
                    name="username"
                    type="text"
                    autoComplete="username"
                    autoCapitalize="none"
                    spellCheck={false}
                    placeholder="Mã sinh viên hoặc tài khoản DUT"
                    aria-describedby="username-error"
                    aria-invalid={usernameError ? true : undefined}
                    required
                  />
                  <svg
                    className="input-icon"
                    viewBox="0 0 24 24"
                    aria-hidden="true"
                  >
                    <circle cx="12" cy="8" r="4" />
                    <path d="M5 21v-2a7 7 0 0 1 14 0v2" />
                  </svg>
                </div>
                <p
                  className="field-error"
                  id="username-error"
                  hidden={!usernameError}
                >
                  {usernameError}
                </p>
              </div>

              <div className="login-field">
                <label htmlFor="password">Mật khẩu</label>
                <div className="input-wrap">
                  <input
                    id="password"
                    value={password}
                    onChange={(event) => {
                      setPassword(event.target.value);
                      setPasswordError('');
                      setStatus('');
                    }}
                    name="password"
                    type={visible ? 'text' : 'password'}
                    autoComplete="current-password"
                    placeholder="Nhập mật khẩu"
                    aria-describedby="password-error"
                    aria-invalid={passwordError ? true : undefined}
                    required
                  />
                  <button
                    className="password-toggle"
                    id="togglePassword"
                    onClick={() => setVisible(!visible)}
                    type="button"
                    aria-label={visible ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
                    aria-controls="password"
                    aria-pressed={visible}
                  >
                    {!visible ? (
                      <svg
                        className="eye-show"
                        viewBox="0 0 24 24"
                        aria-hidden="true"
                      >
                        <path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7S2 12 2 12Z" />
                        <circle cx="12" cy="12" r="3" />
                      </svg>
                    ) : (
                      <svg
                        className="eye-hide"
                        viewBox="0 0 24 24"
                        aria-hidden="true"
                      >
                        <path d="m3 3 18 18M10.6 10.6a2 2 0 0 0 2.8 2.8M9.9 5.2A12 12 0 0 1 12 5c7 0 10 7 10 7a19 19 0 0 1-3.1 3.9M6.1 6.1A20 20 0 0 0 2 12s3 7 10 7a12 12 0 0 0 5.9-1.5" />
                      </svg>
                    )}
                  </button>
                </div>
                <p
                  className="field-error"
                  id="password-error"
                  hidden={!passwordError}
                >
                  {passwordError}
                </p>
              </div>

              <button className="submit" type="submit" disabled={busy}>
                {busy ? 'Đang đăng nhập…' : 'Đăng nhập bằng tài khoản CTSV'}
              </button>
              <p
                className={`login-status${isAuthError ? ' is-error' : ''}`}
                id="loginStatus"
                role="status"
                aria-live="polite"
                aria-atomic="true"
                hidden={!displayStatus}
              >
                {displayStatus}
              </p>

              <div className="account-help" id="account-help" hidden={!help}>
                <strong>Hỗ trợ tài khoản</strong>
                <p>
                  Liên hệ Phòng Công tác Sinh viên để được hướng dẫn cấp lại tài
                  khoản hoặc mật khẩu.
                </p>
              </div>

              <div
                className="account-help"
                id="demo-accounts"
                hidden={!showAccounts}
              >
                <strong>Tài khoản mẫu (mật khẩu chung: {DEMO_PASSWORD})</strong>
                <div
                  style={{
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 6,
                    marginTop: 8,
                    maxHeight: 240,
                    overflowY: 'auto',
                  }}
                >
                  {DEMO_ACCOUNTS.map((acc) => (
                    <button
                      key={acc.username}
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        setUsername(acc.username);
                        setPassword(DEMO_PASSWORD);
                        setUsernameError('');
                        setPasswordError('');
                        setStatus('');
                        void signIn(acc.username, DEMO_PASSWORD);
                      }}
                      style={{
                        textAlign: 'left',
                        padding: '7px 10px',
                        border: '1px solid var(--entry-line)',
                        borderRadius: 8,
                        background: 'var(--entry-surface)',
                        color: 'var(--entry-ink)',
                        fontSize: 12.5,
                      }}
                    >
                      <div
                        style={{
                          display: 'flex',
                          justifyContent: 'space-between',
                          gap: 8,
                        }}
                      >
                        <strong>{acc.displayName}</strong>
                        <code style={{ color: 'var(--entry-blue)' }}>
                          {acc.username}
                        </code>
                      </div>
                      <div style={{ color: 'var(--entry-muted)', fontSize: 11.5 }}>
                        {acc.roleSummary}
                      </div>
                    </button>
                  ))}
                </div>
              </div>
            </form>

            <div className="login-support">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <circle cx="12" cy="12" r="9" />
                <circle cx="12" cy="12" r="4" />
                <path d="m5.6 5.6 3.6 3.6m5.6 5.6 3.6 3.6m0-12.8-3.6 3.6m-5.6 5.6-3.6 3.6" />
              </svg>
              <button
                className="text-button"
                type="button"
                data-account-help=""
                onClick={() => {
                  setHelp(!help);
                  if (!help) setShowAccounts(false);
                }}
                aria-expanded={help}
                aria-controls="account-help"
              >
                Cần hỗ trợ tài khoản?
              </button>
              <span aria-hidden="true" style={{ color: '#9eb2c2' }}>
                ·
              </span>
              <button
                className="text-button"
                type="button"
                onClick={() => {
                  setShowAccounts(!showAccounts);
                  if (!showAccounts) setHelp(false);
                }}
                aria-expanded={showAccounts}
                aria-controls="demo-accounts"
              >
                Tài khoản mẫu
              </button>
            </div>
          </div>
        </section>
      </main>
      <footer className="entry-footer">
        © 2026 · Phòng Công tác Sinh viên · DUT
      </footer>
    </>
  );
}
