import { useEffect, useRef, useState, type ReactNode } from 'react';
import { createRoot } from 'react-dom/client';
import { AppShell } from '../../src/app/layouts/AppShell';
import type { NavGroup } from '../../src/app/navigation/area-model';
import { Icon } from '../../src/shared/ui/Icon';
import { EditorialTabs, ModalDialog, NoticeBanner, SearchBox, SegmentedControl, StatePanel, StatusTag, kitStyles as kit } from '../../src/shared/ui/kit';
import drl from '../../src/features/drl/shared/DrlChrome.module.css';
import '../../src/shared/styles/tokens.css';
import '../../src/shared/styles/reset.css';
import '../../src/shared/styles/global.css';
import '../../src/shared/styles/editorial-tokens.css';
import { CriteriaTable } from './CriteriaTable';
import { EMPTY_SCORES, criteria, exampleScores, form, formatScore, initialStudents, normalizeScores, scenarios, screenNames, validateScores,
  type Scenario, type Scores, type ScoreError, type Screen, type Student } from './model';
import reference from './reference.json';
import styles from './Prototype.module.css';

type Actor = 'sv' | 'lt' | 'gvcn';
type Route = { screen: Screen; scenario: Scenario; student: string; actor: Actor };
type Feedback = { tone: 'info' | 'ok' | 'warn' | 'err'; message: string };
type Dialog = 'self-confirm' | 'leave' | 'class-lock' | 'account' | null;
const defaultRoute: Route = { screen: 'self-ballot', scenario: 'ready', student: 'sv002', actor: 'lt' };
const primary = `${kit.btn} ${kit.btnPrimary}`;
const secondary = `${kit.btn} ${kit.btnSecondary}`;
const danger = `${kit.btn} ${kit.btnDanger}`;
const ROUND = 'Đợt đánh giá rèn luyện học kỳ I';
const TERM = 'Học kỳ I · Năm học 2025–2026';

function readRoute(): Route {
  const query = new URLSearchParams(window.location.search);
  const screen = query.get('screen') as Screen;
  const scenario = query.get('scenario') as Scenario;
  const actor = query.get('actor') as Actor;
  return {
    screen: Object.hasOwn(screenNames, screen) ? screen : defaultRoute.screen,
    scenario: scenarios.some(([value]) => value === scenario) ? scenario : 'ready',
    student: /^sv00[1-6]$/.test(query.get('student') ?? '') ? query.get('student')! : 'sv002',
    actor: ['sv', 'lt', 'gvcn'].includes(actor) ? actor : defaultRoute.actor,
  };
}

function routeUrl(route: Route) {
  return `${window.location.pathname}?${new URLSearchParams(route)}`;
}

function TextLink({ children, onClick, disabled = false }: { children: ReactNode; onClick: () => void; disabled?: boolean }) {
  return <button type="button" className={drl.tableLink} disabled={disabled} onClick={onClick}>{children}</button>;
}

function Facts({ items }: { items: [string, ReactNode][] }) {
  return <dl className={drl.factStrip}>{items.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>;
}

function App() {
  const [route, setRoute] = useState<Route>(readRoute);
  const [students, setStudents] = useState(initialStudents);
  const [selfSaved, setSelfSaved] = useState<Scores>(exampleScores);
  const [hasDraft, setHasDraft] = useState(true);
  const [selfConfirmed, setSelfConfirmed] = useState(false);
  const [locked, setLocked] = useState(false);
  const [scores, setScores] = useState<Scores>(exampleScores);
  const [savedSnapshot, setSavedSnapshot] = useState<Scores>(exampleScores);
  const [errors, setErrors] = useState<ScoreError[]>([]);
  const [feedback, setFeedback] = useState<Feedback>();
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [liveAccess, setLiveAccess] = useState<'initial' | 'expired' | 'extended' | 'revoked'>('initial');
  const [dialog, setDialog] = useState<Dialog>(null);
  const [query, setQuery] = useState('');
  const [stage, setStage] = useState('all');
  const [lifecycle, setLifecycle] = useState<'ACTIVE' | 'HISTORY'>('ACTIVE');
  const pendingMove = useRef<(() => void) | null>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const feedbackRef = useRef<HTMLDivElement>(null);
  const resultFocusPending = useRef(false);
  const scrollPositions = useRef<Record<string, number>>({});
  const previousRoute = useRef(route);
  const selfScenarioSeed = useRef<Scenario | null>(null);
  const dialogTrigger = useRef<HTMLElement | null>(null);
  const isSelf = route.screen.startsWith('self');
  const isBallot = route.screen.endsWith('ballot');
  const { scenario } = route;
  const published = scenario === 'published';
  const classLocked = locked || scenario === 'locked' || published;
  const confirmed = selfConfirmed || scenario === 'confirmed' || scenario === 'class-scored' || published;
  const before = scenario === 'before';
  const expired = scenario === 'expired' || liveAccess === 'expired';
  const extended = scenario === 'extended' || liveAccess === 'extended';
  const denied = ['forbidden', 'revoked'].includes(scenario) || liveAccess === 'revoked' || (!isSelf && route.actor === 'sv' && route.screen !== 'reference');
  const readOnly = scenario === 'readonly' || (!isSelf && route.actor === 'gvcn');
  const hiddenScores = isSelf && before;
  const localResult = validateScores(scores);
  const dirty = isBallot && JSON.stringify(scores) !== JSON.stringify(savedSnapshot);

  const effectiveStudents = students.map(student => {
    if (scenario === 'class-scored' && student.id === 'sv001') return {
      ...student, confirmed: true, saved: true, selfScores: { ...selfSaved }, classScores: exampleScores(0.85),
    };
    if (scenario !== 'class-ready' && scenario !== 'locked' && !published) return student;
    const result = { ...student, expired: !student.confirmed || student.expired,
      saved: student.confirmed, classScores: student.confirmed ? (student.saved ? student.classScores : { ...student.selfScores }) : { ...EMPTY_SCORES } };
    return classLocked ? { ...result, lockedTotal: result.confirmed ? validateScores(result.classScores).total : 0,
      source: result.confirmed ? 'LT_CHAM' as const : 'KHONG_TU_DANH_GIA' as const } : result;
  });
  const student = effectiveStudents.find(item => item.id === route.student) ?? effectiveStudents[1];
  const ownStudent = effectiveStudents[0];
  const editable = isBallot && !denied && !readOnly && !before && !expired && !classLocked && !uncertain
    && (isSelf ? !confirmed : route.actor === 'lt' && student.confirmed);
  const canSuggest = !isSelf && route.actor === 'lt' && student.confirmed && !student.saved
    && !before && !expired && !readOnly && !classLocked;
  const blocked = effectiveStudents.filter(item => item.confirmed ? !item.saved : !item.expired);
  const savedCount = effectiveStudents.filter(item => item.saved).length;
  const confirmedCount = effectiveStudents.filter(item => item.confirmed).length;

  useEffect(() => {
    setLiveAccess('initial');
    let initial: Scores;
    if (route.screen === 'self-ballot') {
      const seedScenario = selfScenarioSeed.current !== route.scenario;
      if (seedScenario) setHasDraft(route.scenario !== 'not-saved' && route.scenario !== 'before');
      initial = seedScenario && ['before', 'not-saved', 'blank-saved'].includes(route.scenario) ? { ...EMPTY_SCORES }
        : ['confirmed', 'published', 'class-scored'].includes(route.scenario) ? normalizeScores(selfSaved, true) : { ...selfSaved };
      if (seedScenario) setSelfSaved(initial);
      selfScenarioSeed.current = route.scenario;
    } else {
      initial = student.confirmed && student.saved ? { ...student.classScores }
        : canSuggest ? { ...student.selfScores } : { ...EMPTY_SCORES };
    }
    setScores(initial); setSavedSnapshot(initial); setErrors([]); setFeedback(undefined); setUncertain(false);
    setLifecycle(route.scenario === 'published' ? 'HISTORY' : 'ACTIVE');
    requestAnimationFrame(() => contentRef.current?.scrollTo({ top: scrollPositions.current[route.screen] ?? 0 }));
    previousRoute.current = route;
  }, [route.screen, route.scenario, route.student, route.actor]);

  useEffect(() => {
    if (!dialog) return;
    const trap = (event: KeyboardEvent) => {
      if (event.key !== 'Tab') return;
      const modal = document.querySelector<HTMLDialogElement>('dialog[open]');
      const targets = [...(modal?.querySelectorAll<HTMLElement>('button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), [tabindex="0"]') ?? [])]
        .filter(element => element.getClientRects().length > 0);
      const first = targets[0], last = targets.at(-1);
      if (!first || !last) return;
      if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
      else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
    };
    document.addEventListener('keydown', trap, true);
    return () => document.removeEventListener('keydown', trap, true);
  }, [dialog]);

  useEffect(() => {
    // Run after the removed ModalDialog has restored/cleared its previous focus.
    // Focusing in a paint callback can race with that dialog's passive cleanup.
    if (!dialog && feedback && resultFocusPending.current && feedbackRef.current) {
      feedbackRef.current.focus();
      feedbackRef.current.scrollIntoView({ block: 'nearest' });
      resultFocusPending.current = false;
    }
  }, [dialog, feedback]);

  useEffect(() => {
    const unload = (event: BeforeUnloadEvent) => { if (dirty) event.preventDefault(); };
    window.addEventListener('beforeunload', unload);
    return () => window.removeEventListener('beforeunload', unload);
  }, [dirty]);

  useEffect(() => {
    const pop = () => {
      const target = readRoute();
      if (dirty || busy) {
        window.history.pushState(null, '', routeUrl(previousRoute.current));
        if (!busy) { pendingMove.current = () => go(target); setDialog('leave'); }
      } else setRoute(target);
    };
    window.addEventListener('popstate', pop);
    return () => window.removeEventListener('popstate', pop);
  }, [dirty, busy]);

  function go(next: Route) {
    if (next.scenario !== route.scenario) {
      selfScenarioSeed.current = null;
      setSelfConfirmed(false); setLocked(false);
    }
    scrollPositions.current[route.screen] = contentRef.current?.scrollTop ?? window.scrollY;
    window.history.pushState(null, '', routeUrl(next));
    setRoute(next); setDialog(null);
  }

  function move(next: Partial<Route>) {
    if (busy) return;
    const target = { ...route, ...next };
    if (dirty) { pendingMove.current = () => go(target); setDialog('leave'); }
    else go(target);
  }

  function reset() {
    const action = () => {
      setStudents(initialStudents()); setSelfSaved(exampleScores()); setHasDraft(true); setSelfConfirmed(false); setLocked(false);
      selfScenarioSeed.current = null;
      go({ ...defaultRoute }); setScores(exampleScores()); setSavedSnapshot(exampleScores()); setFeedback(undefined);
    };
    if (dirty) { pendingMove.current = action; setDialog('leave'); } else action();
  }

  function navigateMenu(path: string) {
    if (path.startsWith('/lop')) move({ screen: 'class-list', scenario: 'ready' });
    else if (path.startsWith('/ca-nhan')) move({ screen: 'self-list', scenario: 'ready' });
    else move({ screen: 'reference', scenario: 'ready' });
  }

  function changeScore(id: string, value: string) {
    setScores(current => ({ ...current, [id]: value }));
    setErrors([]); setFeedback(undefined);
  }

  function simulateAccess(next: 'expired' | 'extended' | 'revoked') {
    if (busy) return;
    setLiveAccess(next);
    if (next === 'revoked') {
      setScores({ ...EMPTY_SCORES }); setSavedSnapshot({ ...EMPTY_SCORES });
      setErrors([]); setFeedback(undefined); setDialog(null);
    }
  }

  function validate() {
    const result = validateScores(scores);
    setErrors(result.errors);
    return result.valid;
  }

  function showFeedback(next: Feedback, focusResult = false) {
    resultFocusPending.current = focusResult;
    setFeedback(next);
    requestAnimationFrame(() => {
      feedbackRef.current?.scrollIntoView({ block: 'nearest' });
    });
  }

  function save(kind: 'draft' | 'confirm' | 'class') {
    if (busy || !editable || !validate()) return;
    setBusy(true);
    window.setTimeout(() => {
      setBusy(false);
      if (scenario === 'write-error') {
        setDialog(null);
        showFeedback({ tone: 'err', message: 'Không thể lưu điểm lúc này. Nội dung đang nhập được giữ nguyên; bạn có thể thử lưu lại.' });
        return;
      }
      const normalized = normalizeScores(scores, kind !== 'draft');
      setScores(normalized); setSavedSnapshot(normalized);
      if (kind === 'class') {
        setStudents(current => current.map(item => item.id === student.id ? { ...item, saved: true, classScores: normalized } : item));
      } else {
        setSelfSaved(normalized); setHasDraft(true);
        if (kind === 'confirm') {
          setSelfConfirmed(true);
          setStudents(current => current.map(item => item.id === 'sv001' ? { ...item, confirmed: true, selfScores: normalized } : item));
        }
      }
      setDialog(null);
      if (scenario === 'reload-error') {
        showFeedback({ tone: 'warn', message: 'Đã ghi thành công. Chưa tải lại được dữ liệu; chỉ cần thử đọc lại, không gửi lại lệnh lưu.' }, kind === 'confirm');
        setUncertain(true);
      } else if (scenario === 'timeout') {
        showFeedback({ tone: 'warn', message: 'Chưa nhận được phản hồi lưu. Cần kiểm tra trạng thái đã lưu trước khi thực hiện tiếp.' }, kind === 'confirm');
        setUncertain(true);
      } else showFeedback({ tone: 'ok', message: kind === 'draft' ? 'Đã lưu nháp. Bạn có thể tiếp tục chỉnh sửa.'
        : kind === 'confirm' ? 'Đã xác nhận tự đánh giá. Phần điểm cá nhân đã được khóa.' : 'Đã lưu điểm lớp. Kết quả chưa chính thức.' }, kind === 'confirm');
    }, 450);
  }

  function lockClass() {
    if (busy || blocked.length || before || classLocked || readOnly || denied || route.actor !== 'lt') return;
    setBusy(true);
    window.setTimeout(() => {
      setStudents(effectiveStudents.map(item => ({ ...item,
        lockedTotal: item.confirmed ? validateScores(item.classScores).total : 0,
        source: item.confirmed ? 'LT_CHAM' : 'KHONG_TU_DANH_GIA',
      })));
      setLocked(true); setDialog(null); setBusy(false);
      showFeedback({ tone: 'ok', message: 'Đã chốt điểm lớp. Điểm toàn lớp đã được khóa; chưa lập hồ sơ và chưa công bố kết quả.' }, true);
    }, 500);
  }

  function back() {
    move({ screen: isSelf ? 'self-list' : route.screen === 'class-overview' ? 'class-list' : 'class-overview' });
  }

  const groups: NavGroup[] = [
    { id: 'area-ca-nhan', label: 'Cá nhân', kind: 'dropdown', icon: 'user', items: [
      { id: 'self-drl', label: 'Điểm rèn luyện', path: '/ca-nhan/drl', href: '/ca-nhan/drl', sectionLabel: 'Cá nhân', groupLabel: 'Cá nhân' },
    ] },
    ...(route.actor === 'sv' ? [] : [{ id: 'area-lop', label: 'Lớp', kind: 'dropdown' as const, icon: 'users' as const, items: [
      { id: 'class-drl', label: 'Điểm rèn luyện', path: '/lop/drl', href: '/lop/drl', sectionLabel: 'Lớp', groupLabel: 'Lớp' },
    ] }]),
  ];

  const commonBanner = classLocked ? <NoticeBanner tone="info" title={published ? 'Đợt đã công bố · Chỉ đọc' : 'Lớp đã chốt điểm · Chỉ đọc'}>
    {isSelf ? confirmed ? 'Phần điểm cá nhân đã được khóa.'
      : 'Bạn chưa xác nhận trước khi lớp chốt. Nháp cá nhân chỉ mình bạn được xem. Tổng cá nhân đối chiếu: 0,0.'
      : 'Điểm toàn lớp đã khóa. Hoàn thiện họp và lập hồ sơ thuộc bước tiếp theo.'}
  </NoticeBanner> : confirmed && isSelf ? <NoticeBanner tone="ok" title="Đã xác nhận tự đánh giá">Xác nhận lúc 14:30, 20/12/2026. Bạn không thể sửa điểm cá nhân.</NoticeBanner>
    : before ? <NoticeBanner tone="info" title={isSelf ? 'Chưa đến thời gian tự đánh giá' : 'Chưa đến thời gian chấm điểm lớp'}>
      {isSelf ? 'Bạn có thể xem tiêu chí và hướng dẫn. Bắt đầu nhập điểm từ 08:00, 22/12/2026.' : 'Chỉ xem danh sách và tiến độ xác nhận. Mở chi tiết phiếu từ 08:00, 25/12/2026.'}
    </NoticeBanner> : expired ? <NoticeBanner tone="warn" title={isSelf ? 'Đã hết hạn tự đánh giá · Chưa xác nhận' : 'Đã hết hạn nhập điểm lớp'}>
      {isSelf ? 'Nháp cá nhân được giữ nguyên và chỉ mình bạn được xem. Tổng cá nhân đối chiếu là 0,0.'
        : 'Không thể nhập hoặc sửa điểm lớp. Vẫn có thể chốt lớp nếu đủ điều kiện; thiếu điểm LT cần CTSV kéo dài lịch chấm.'}
    </NoticeBanner> : readOnly ? <NoticeBanner tone="info" title="Chế độ chỉ đọc">{route.actor === 'gvcn' ? 'GVCN được xem điểm nhưng không sửa điểm lớp hoặc chốt lớp.' : 'Bạn có quyền xem; hiện không có quyền nhập hoặc xác nhận điểm.'}</NoticeBanner>
      : extended ? <NoticeBanner tone="info" title={isSelf ? 'Đang trong hạn bổ sung' : 'Khung chấm lớp đã được kéo dài'}>
        {isSelf ? 'Hạn xác nhận của bạn: 17:00, 28/12/2026. LT chỉ chấm sau khi bạn xác nhận.'
          : 'Đã kiểm tra lại quyền và trạng thái. Bạn có thể tiếp tục từ phần điểm đang nhập.'}
      </NoticeBanner> : null;

  function lifecycleTabs() {
    return <EditorialTabs baseId="lifecycle" ariaLabel="Giai đoạn đợt đánh giá" activeTab={lifecycle}
      tabs={[{ id: 'ACTIVE', label: 'Hiện hành' }, { id: 'HISTORY', label: 'Lịch sử' }]} onSelect={setLifecycle} />;
  }

  function lists() {
    const isHistory = lifecycle === 'HISTORY';
    const personalTotal = isHistory ? 76 : before ? null : confirmed ? validateScores(selfSaved).total : expired || classLocked ? 0 : null;
    const ownClassTotal = isHistory ? 71 : before ? null : classLocked && ownStudent.lockedTotal != null ? ownStudent.lockedTotal
      : ownStudent.saved ? validateScores(ownStudent.classScores).total : null;
    return <>
      {lifecycleTabs()}
      <div role="tabpanel" id={`lifecycle-panel-${lifecycle}`} aria-labelledby={`lifecycle-tab-${lifecycle}`}>
        <div className={`${drl.tableFrame} ${styles.tableScroll}`} tabIndex={0} role="region" aria-label={isSelf ? 'Danh sách phiếu' : 'Danh sách lớp'}>
          <table className={`${styles.listTable} ${isSelf ? styles.personalList : ''}`}>
            <thead><tr><th scope="col">{isSelf ? 'Đợt / Học kỳ' : 'Lớp / Đợt / Học kỳ'}</th><th scope="col">Trạng thái</th>
              <th scope="col">{isSelf ? 'Hạn xác nhận' : 'Lịch chấm lớp'}</th>
              {isSelf ? <><th scope="col">Điểm cá nhân</th><th scope="col">Điểm lớp</th></> : <th scope="col">Tiến độ</th>}<th scope="col">Thao tác</th></tr></thead>
            <tbody>{(isHistory ? [0, 1] : [0]).map(index => <tr key={index}>
              <td><strong>{isSelf ? ROUND : 'Lớp 22TCLC_DT1'}</strong><small>{isSelf ? (isHistory ? `Học kỳ ${index === 0 ? 'II' : 'I'} · Năm học 2024–2025` : TERM) : `${ROUND} · ${isHistory ? '2024–2025' : '2025–2026'}`}</small></td>
              <td><StatusTag tone={isHistory || classLocked ? 'muted' : 'info'} label={isHistory ? 'Đã công bố' : classLocked ? 'Lớp đã chốt'
                : isSelf ? confirmed ? 'Đã xác nhận' : before ? 'Chưa đến giờ' : expired ? 'Đã hết hạn' : 'Chưa xác nhận' : before ? 'Chờ khung chấm' : 'Đang chấm cấp lớp'} /></td>
              <td>{isHistory ? 'Đã kết thúc' : isSelf ? extended ? '17:00, 28/12/2026 · Hạn bổ sung' : '17:00, 24/12/2026' : '25/12 → 30/12/2026'}</td>
              {isSelf && <><td className={styles.numeric}>{personalTotal === null ? '—' : formatScore(personalTotal)}
                {!isHistory && !confirmed && (expired || classLocked) && <small>Hết hạn · Chưa xác nhận</small>}</td>
                <td className={styles.numeric}>{ownClassTotal === null ? '—' : <>{formatScore(ownClassTotal)}
                  {!isHistory && <small>Chưa chính thức</small>}
                  {classLocked && ownStudent.source === 'KHONG_TU_DANH_GIA' && <small>Không tự đánh giá</small>}</>}</td></>}
              {!isSelf && <td><span>SV xác nhận: {isHistory ? 6 : confirmedCount}/6</span>{(!before || isHistory) && <small>LT đã chấm: {isHistory ? 4 : savedCount}/6</small>}</td>}
              <td><TextLink onClick={() => move({ screen: isSelf ? 'self-ballot' : 'class-overview',
                scenario: isHistory ? 'published' : scenario === 'published' ? 'ready' : scenario })}>{isSelf ? 'Mở phiếu' : 'Mở lớp'} <Icon name="arrow" size={14} /></TextLink></td>
            </tr>)}</tbody>
          </table>
        </div>
        <p className={styles.helper}>{isHistory ? 'Các đợt đã công bố, chỉ đọc.' : 'Các đợt đã mở và chưa công bố. Đợt chưa được CTSV mở không xuất hiện ở đây.'}</p>
      </div>
    </>;
  }

  function overview() {
    const folded = query.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase().replaceAll('đ', 'd');
    const visible = effectiveStudents.filter(item => {
      const text = `${item.code} ${item.name}`.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase().replaceAll('đ', 'd');
      return text.includes(folded) && (before || stage === 'all' || stage === 'waiting-self' && !item.confirmed
        || stage === 'waiting-class' && item.confirmed && !item.saved || stage === 'saved' && item.saved);
    });
    return <>
      <Facts items={[
        ['Sinh viên', `${students.length}`], ['SV đã xác nhận', `${confirmedCount}/${students.length}`],
        ...(!before ? [['LT thực sự đã chấm', `${savedCount}/${students.length}`],
          [classLocked ? 'Hoàn tất sau chốt' : 'Điều kiện chốt', classLocked ? `${students.length}/${students.length}` : blocked.length ? `${blocked.length} phiếu đang chặn` : 'Đủ điều kiện']] as [string, ReactNode][] : []),
      ]} />
      {commonBanner}
      <div className={styles.filters}><SearchBox label="MSSV hoặc họ tên" placeholder="Tìm MSSV hoặc họ tên" value={query} onChange={setQuery} />
        {!before && <div className={drl.segmentedFilters}><SegmentedControl ariaLabel="Trạng thái chấm điểm" value={stage} onChange={setStage}
          options={[{ value: 'all', label: 'Tất cả' }, { value: 'waiting-self', label: 'Chờ SV xác nhận' }, { value: 'waiting-class', label: 'Chờ LT chấm' }, { value: 'saved', label: 'LT đã chấm' }]} /></div>}
      </div>
      {!visible.length ? <StatePanel empty emptyTitle="Không có sinh viên phù hợp" emptyMessage="Thử thay đổi từ khóa hoặc trạng thái lọc."
        emptyAction={<button type="button" className={secondary} onClick={() => { setQuery(''); setStage('all'); }}>Xóa bộ lọc</button>} />
        : <div className={`${drl.tableFrame} ${styles.tableScroll}`} tabIndex={0} role="region" aria-label="Tiến độ sinh viên">
          <table className={styles.rosterTable}><thead><tr><th scope="col">MSSV</th><th scope="col">Họ tên</th><th scope="col">SV xác nhận</th>
            {!before && <><th scope="col">LT chấm</th><th scope="col">Điểm cá nhân</th><th scope="col">Điểm lớp</th></>}<th scope="col">Thao tác</th></tr></thead>
            <tbody>{visible.map(item => <tr key={item.id}>
              <td>{item.code}</td><td><strong>{item.name}</strong>{item.id === 'sv001' && <small>Lớp trưởng · Phiếu của chính mình</small>}</td>
              <td><StatusTag tone={item.confirmed ? 'ok' : item.expired ? 'muted' : 'warn'} label={item.confirmed ? 'Đã xác nhận' : 'Chưa xác nhận'} />
                {!item.confirmed && <small>{item.expired ? 'Đã hết mọi hạn' : 'Còn hạn bổ sung đến 28/12'}</small>}</td>
              {!before && <td>{item.saved ? <StatusTag tone="ok" label="Đã lưu điểm" /> : <span className={styles.muted}>Chưa chấm</span>}</td>}
              {!before && <td className={styles.numeric}>{item.confirmed ? formatScore(validateScores(item.selfScores).total)
                : item.expired || classLocked ? <>{formatScore(0)}<small>Chưa xác nhận</small></> : '—'}</td>}
              {!before && <td className={styles.numeric}>{classLocked && item.lockedTotal != null ? <><strong>{formatScore(item.lockedTotal)}</strong>
                <small>{item.source === 'KHONG_TU_DANH_GIA' ? 'Không tự đánh giá' : 'LT chấm'}</small>
                {!published && <small>Chưa chính thức</small>}</>
                : item.saved ? <><strong>{formatScore(validateScores(item.classScores).total)}</strong><small>Chưa chính thức</small></> : '—'}</td>}
              <td>{before ? <span className={styles.muted}>Chưa mở chi tiết</span> : <TextLink onClick={() => move({ screen: 'class-ballot', student: item.id })}>Xem phiếu</TextLink>}</td>
            </tr>)}</tbody>
          </table>
        </div>}
      <p className={styles.helper}>{visible.length}/{students.length} sinh viên · MSSV và danh tính trong demo đều là giả. Nháp chưa xác nhận không xuất hiện trong vùng Lớp.</p>
      {!classLocked && !readOnly && route.actor === 'lt' && !before && <div className={styles.lockArea}>
        <div><strong>Chốt điểm toàn lớp</strong><p className={styles.helper}>Khóa điểm sau khi lớp thống nhất kết quả. Không thể hoàn tác.</p></div>
        <button type="button" className={danger} onClick={() => setDialog('class-lock')}>Chốt điểm lớp</button>
      </div>}
      {feedback && feedbackPanel()}
    </>;
  }

  function feedbackPanel() {
    return <div ref={feedbackRef} className={styles.feedback} tabIndex={-1} role="region" aria-label="Kết quả thao tác"><NoticeBanner tone={feedback!.tone} action={uncertain ? <button type="button" className={secondary}
      onClick={() => { setUncertain(false); setFeedback({ tone: 'ok', message: 'Đã đọc lại trạng thái: dữ liệu đã được lưu. Không gửi thêm lệnh ghi.' }); }}>
      {scenario === 'timeout' ? 'Kiểm tra trạng thái' : 'Thử đọc lại'}</button> : undefined}>{feedback!.message}</NoticeBanner></div>;
  }

  function ballot() {
    const noDraft = !hasDraft;
    const ownDraftEmpty = hasDraft && Object.values(selfSaved).every(value => !value);
    return <>
      <Facts items={isSelf ? [
        ['Sinh viên', 'Nguyễn Minh An · 00010001'], ['Lớp đánh giá', '22TCLC_DT1'],
        ['Bắt đầu tự đánh giá', before ? '08:00, 22/12/2026' : '08:00, 18/12/2026'],
        ['Hạn xác nhận', extended ? '17:00, 28/12/2026 · Hạn bổ sung' : '17:00, 24/12/2026'],
      ] : [['Sinh viên', `${student.name} · ${student.code}`], ['Lớp đánh giá', '22TCLC_DT1'],
        ['Khung chấm lớp', '25/12 → 30/12/2026'], ['Trạng thái phiếu', student.saved ? 'LT đã lưu điểm' : student.confirmed ? 'Chờ LT chấm' : 'SV chưa xác nhận']]} />
      {commonBanner}
      {dirty && expired && <NoticeBanner tone="warn" title="Thay đổi chưa lưu">
        Các thay đổi chưa lưu chưa được ghi nhận. Nội dung đang nhập được giữ để đối chiếu; chỉ có thể lưu tiếp khi được gia hạn và kiểm tra lại quyền.
      </NoticeBanner>}
      {!isSelf && !student.confirmed && <NoticeBanner tone={student.expired ? 'warn' : 'info'} title="SV chưa xác nhận tự đánh giá">
        {student.expired ? 'Đã hết mọi hạn. LT không chấm thay; khi chốt lớp, phiếu có tổng 0 từ nguồn không tự đánh giá.'
          : 'SV còn hạn bổ sung. LT phải đợi SV xác nhận trước khi chấm; phiếu này đang chặn chốt lớp.'}
        {' '}Nháp cá nhân được giữ kín.
      </NoticeBanner>}
      {canSuggest && <NoticeBanner tone="info">
        Điểm lớp đang gợi ý từ điểm SV đã xác nhận. Chưa có điểm lớp được lưu; hãy rà soát rồi bấm “Lưu điểm lớp”.
      </NoticeBanner>}
      {isSelf && !before && !confirmed && <div className={styles.draftLine}>
        <StatusTag tone="muted" label={noDraft ? 'Chưa lưu nháp' : 'Đã lưu nháp'} />
        <span>{dirty ? 'Có thay đổi chưa lưu' : ownDraftEmpty ? 'Nháp đã lưu, toàn bộ ô điểm còn trống.' : noDraft ? 'Bạn có thể xác nhận trực tiếp.' : 'Nháp chỉ mình bạn được xem.'}</span>
      </div>}
      <div className={styles.formIntro}><h2>Phiếu đánh giá kết quả rèn luyện</h2>
        <span>RL2120 · Phiên bản 1 · {form.groups.length} nhóm · {criteria.length} tiêu chí chấm</span>
        <p>{form.instructions} {isSelf ? 'Điểm cá nhân dùng để đối chiếu khi lớp đánh giá.' : 'Điểm lớp ghi theo kết quả lớp thống nhất.'}</p>
      </div>
      <CriteriaTable key={`${route.screen}-${scenario}-${student.id}`} scores={scores} selfScores={isSelf ? undefined : student.selfScores}
        isClass={!isSelf} editable={editable} busy={busy} hidden={hiddenScores}
        absent={isSelf ? noDraft && !dirty : !dirty && (!student.confirmed || !student.saved && !canSuggest)}
        selfVisible={!isSelf && student.confirmed} errors={errors} onChange={changeScore} />
      {errors.length > 0 && <NoticeBanner tone="err" title="Chưa thể lưu phiếu">{errors.length} lỗi cần sửa. Nhóm có lỗi đã được mở; điểm đang nhập được giữ nguyên.</NoticeBanner>}
      {!isSelf && classLocked && student.lockedTotal != null && <div className={styles.lockedSource}>
        Tổng lớp đã chốt: <strong>{formatScore(student.lockedTotal)}</strong> · Nguồn: {student.source === 'KHONG_TU_DANH_GIA' ? 'Không tự đánh giá' : 'LT chấm'} · {published ? 'Đã công bố' : 'Chưa chính thức'}
      </div>}
      {feedback && feedbackPanel()}
      <div className={styles.actions}>
        <span className={styles.helper}>{busy ? 'Đang ghi dữ liệu mô phỏng…' : published ? 'Đợt đã công bố · Chỉ đọc' : dirty ? 'Có thay đổi chưa lưu' : confirmed && isSelf ? 'Phần cá nhân đã khóa' : 'Điểm chưa công bố là kết quả chưa chính thức'}</span>
        <div>{editable || busy ? isSelf ? <>
          <button type="button" className={secondary} disabled={busy} onClick={() => save('draft')}>{busy ? 'Đang xử lý…' : 'Lưu nháp'}</button>
          <button type="button" className={primary} disabled={busy} onClick={event => { if (validate()) { dialogTrigger.current = event.currentTarget; setDialog('self-confirm'); } }}>Xác nhận</button>
        </> : <button type="button" className={primary} disabled={busy} onClick={() => save('class')}>{busy ? 'Đang lưu…' : 'Lưu điểm lớp'}</button>
          : <button type="button" className={secondary} onClick={back}>Về danh sách</button>}</div>
      </div>
    </>;
  }

  function referencePage() {
    return <div className={styles.reference}>
      <NoticeBanner tone="info" title={`Bản đối chiếu ${reference.version} · Khung UI đã chốt`}>
        Các quyết định UI đã được duyệt và cập nhật theo hội thoại. Mục “Chờ contract” là việc tích hợp phải hoàn thiện trước code phụ thuộc. Dữ liệu và thao tác trong demo là mô phỏng, không nghiệm thu Backend hoặc DB.
      </NoticeBanner>
      <p><a href="./UI-BRIEF.md" target="_blank" rel="noreferrer">Mở bản phác thảo UI dùng để triển khai DRL-108/109</a></p>
      <h2>Các quyết định và ranh giới</h2>
      <div className={`${drl.tableFrame} ${styles.tableScroll}`} tabIndex={0} role="region" aria-label="Quyết định thiết kế">
        <table className={styles.decisions}><thead><tr><th scope="col">Mục</th><th scope="col">Trạng thái</th><th scope="col">Nội dung đối chiếu</th></tr></thead>
          <tbody>{reference.decisions.map(item => <tr key={item.id}><th scope="row">{item.id}</th><td><StatusTag
            tone={item.status === 'approved' ? 'ok' : item.status === 'contract' ? 'info' : 'warn'}
            label={item.status === 'approved' ? 'Đã chốt' : item.status === 'contract' ? 'Theo contract' : 'Chờ contract'} /></td>
            <td><strong>{item.title}</strong><p>{item.detail}</p></td></tr>)}</tbody>
        </table>
      </div>
      <h2>Điểm khác mô tả UI cũ cần đồng bộ trước triển khai</h2>
      <ul>{reference.contractDifferences.map(text => <li key={text}>{text}</li>)}</ul>
      <h2>Thành phần tái sử dụng</h2><p>{reference.components.join(' · ')}</p>
      <h2>Thao tác thử</h2><ol>
        <li>Mở phiếu cá nhân, thu nhóm I, mở lại và nhập 2,35. Rời ô để xem 2,4; thử 2,300 để thấy lỗi.</li>
        <li>Thay đổi điểm rồi bấm quay lại: chọn tiếp tục sửa hoặc bỏ thay đổi. Lưu nháp, xác nhận và kiểm phiếu bị khóa.</li>
        <li>Chuyển sang Lớp: lọc Chờ LT chấm, mở phiếu, sửa và lưu điểm; quay lại kiểm tiến độ.</li>
        <li>Bấm Chốt điểm lớp ở Tổng quan: xem người còn chặn. Chọn tình huống “Lớp · Đủ điều kiện chốt” để thử thành công.</li>
        <li>Đổi tình huống để xem trước giờ, hết hạn, nháp toàn trống, quyền bị thu hồi, lỗi ghi và mất phản hồi.</li>
      </ol>
      <h2>Giới hạn demo</h2><p>Dữ liệu chỉ tồn tại trong bộ nhớ. Làm mới trang sẽ khởi tạo lại ví dụ. Không gọi API nghiệp vụ, không đăng nhập, không đọc/ghi DEV hoặc SQL test, không ký số. Các thao tác lưu/chốt là SIMULATED.</p>
      <p>Các bảng SV/LT có hai tổng Điểm cá nhân → Điểm lớp và không có xếp loại. Họp lớp, PDF, ký số và tra cứu điểm cuối/điều chỉnh thuộc các task sau.</p>
      <h2>Nguồn đối chiếu</h2><ul>{reference.sources.map(text => <li key={text}>{text}</li>)}</ul>
      <p>Biểu mẫu được trích nguyên nội dung từ bốn CSV chuẩn dự án; không phải dữ liệu seed DEV. Manifest và hash nguồn nằm trong form.json.</p>
    </div>;
  }

  function pageContent() {
    if (route.screen === 'reference') return referencePage();
    if (denied) return <div className={styles.stateStandalone} role="alert"><Icon name="lock" size={28} /><h2>{scenario === 'revoked' || liveAccess === 'revoked' ? 'Quyền truy cập đã thay đổi' : 'Không đủ quyền truy cập'}</h2>
      <p>{scenario === 'revoked' || liveAccess === 'revoked' ? 'Bạn không còn quyền xem nội dung này. Không có thao tác ghi mới nào được thực hiện.' : 'Bạn không được phép xem phiếu hoặc lớp này.'}</p>
      <button type="button" className={secondary} onClick={() => move({ screen: 'self-list', scenario: 'ready', actor: 'sv' })}>Về khu vực cá nhân</button></div>;
    if (scenario === 'loading') return <StatePanel loading />;
    if (scenario === 'error') return <StatePanel error={new Error('Không thể kết nối để tải dữ liệu. Vui lòng thử lại.')}
      onRetry={() => move({ scenario: 'ready' })} />;
    if (scenario === 'empty') return <StatePanel empty emptyTitle={isSelf ? 'Chưa có phiếu đánh giá' : 'Chưa có lớp được phân công'}
      emptyMessage={isSelf ? 'Bạn chưa có phiếu trong các đợt được mở. Đợt đang được CTSV lập chưa xuất hiện ở đây.' : 'Khi được phân công LT hoặc GVCN, lớp tương ứng sẽ xuất hiện tại đây.'} />;
    if (route.screen.endsWith('list')) return lists();
    if (route.screen === 'class-overview') return overview();
    if (!isSelf && before) return <>{commonBanner}<button type="button" className={secondary} onClick={() => move({ screen: 'class-overview' })}>Xem danh sách và tiến độ</button></>;
    return ballot();
  }

  return <AppShell username="demo.ui" displayName="Nguyễn Minh An · Dữ liệu giả" busy={busy} skin="editorial" groups={groups}
    currentPath={isSelf ? '/ca-nhan/drl' : '/lop/drl'} onNavigate={navigateMenu}
    onChangePassword={() => setDialog('account')} onLogout={async () => setDialog('account')}>
    <div className={styles.prototype}>
      <div className={styles.demoBar}>
        <div className={styles.demoIdentity}><strong>NGUỒN ĐỐI CHIẾU UI</strong><span>DRL-108 / 109 · {reference.version} · Dữ liệu giả</span></div>
        <div className={styles.demoControls}>
          <label>Ngữ cảnh thử<select aria-label="Ngữ cảnh thử" value={route.actor} disabled={busy} onChange={event => move({ actor: event.target.value as Actor,
            screen: event.target.value === 'sv' ? 'self-ballot' : event.target.value === 'gvcn' ? 'class-overview' : route.screen })}>
            <option value="sv">SV</option><option value="lt">SV kiêm LT</option><option value="gvcn">GVCN · Chỉ đọc</option></select></label>
          <label>Màn hình<select aria-label="Màn hình demo" value={route.screen} disabled={busy} onChange={event => move({ screen: event.target.value as Screen })}>
            {Object.entries(screenNames).map(([key, name]) => <option key={key} value={key}>{name}</option>)}</select></label>
          <label>Tình huống<select aria-label="Tình huống demo" value={scenario} disabled={busy} onChange={event => move({ scenario: event.target.value as Scenario })}>
            {scenarios.map(([value, name]) => <option key={value} value={value}>{name}</option>)}</select></label>
          <button type="button" className={secondary} onClick={() => move({ screen: route.screen === 'reference' ? 'self-ballot' : 'reference' })}>Đối chiếu</button>
          <button type="button" className={styles.resetButton} disabled={busy} onClick={reset} aria-label="Đặt lại dữ liệu demo"><Icon name="refresh" size={16} /></button>
        </div>
        {scenario === 'deadline-change' && isBallot && <div className={styles.simulationEvents} role="group" aria-label="Sự kiện mô phỏng khi đang nhập">
          <span>Chỉ dùng thử demo:</span>
          <button type="button" className={secondary} disabled={busy || denied} onClick={() => simulateAccess('expired')}>Mô phỏng hết hạn</button>
          <button type="button" className={secondary} disabled={busy || denied} onClick={() => simulateAccess('extended')}>Mô phỏng gia hạn</button>
          <button type="button" className={secondary} disabled={busy || denied} onClick={() => simulateAccess('revoked')}>Mô phỏng thu hồi quyền đọc</button>
        </div>}
      </div>
      <div ref={contentRef} className={styles.pageScroll}>
        <div className={styles.page}>
          <nav aria-label="Đường dẫn" className={styles.breadcrumb}>
            <button type="button" onClick={() => move({ screen: isSelf ? 'self-list' : 'class-list' })}>{isSelf ? 'Cá nhân' : 'Lớp'}</button>
            <span aria-hidden="true">/</span><span>Điểm rèn luyện</span>
            {!route.screen.endsWith('list') && <><span aria-hidden="true">/</span><span>{screenNames[route.screen]}</span></>}
          </nav>
          <header className={styles.pageHeader}>
            <div><h1 className={drl.pageTitle}>{screenNames[route.screen]}</h1>
              {route.screen !== 'reference' && <p>{route.screen.startsWith('class') && !route.screen.endsWith('list') ? '22TCLC_DT1 · ' : ''}{TERM}</p>}</div>
            {route.screen !== 'reference' && !route.screen.endsWith('list') && <button type="button" className={secondary} disabled={busy} onClick={back}><Icon name="chevron-left" size={15} />{route.screen === 'class-ballot' ? 'Về tổng quan lớp' : 'Về danh sách'}</button>}
          </header>
          {pageContent()}
          <footer className={styles.pageFoot}>Bản demo {reference.version} · Đối chiếu UI DRL-108 / DRL-109 · Dữ liệu và thao tác mô phỏng</footer>
        </div>
      </div>
    </div>
    {dialog === 'self-confirm' && <ModalDialog title="Xác nhận tự đánh giá?" busy={busy} onClose={() => {
      setDialog(null); requestAnimationFrame(() => dialogTrigger.current?.focus());
    }} footer={<>
      <button type="button" className={secondary} disabled={busy} onClick={() => setDialog(null)}>Quay lại sửa</button>
      <button type="button" className={primary} disabled={busy} onClick={() => save('confirm')}>{busy ? 'Đang xác nhận…' : 'Xác nhận'}</button>
    </>}><p>Tổng tự chấm: <strong>{formatScore(localResult.total)} / {formatScore(form.max)}</strong></p>
      <p>Sau xác nhận, bạn không thể sửa điểm cá nhân.</p></ModalDialog>}
    {dialog === 'leave' && <ModalDialog title="Rời phiếu?" onClose={() => { setDialog(null); pendingMove.current = null; }} footer={<>
      <button type="button" className={secondary} onClick={() => { setDialog(null); pendingMove.current = null; }}>Tiếp tục chỉnh sửa</button>
      <button type="button" className={danger} onClick={() => { const action = pendingMove.current; pendingMove.current = null; action?.(); }}>Bỏ thay đổi và rời</button>
    </>}>Các thay đổi chưa lưu sẽ bị bỏ.</ModalDialog>}
    {dialog === 'class-lock' && <ModalDialog title="Chốt điểm lớp?" size={blocked.length ? 'lg' : 'md'} busy={busy} onClose={() => setDialog(null)} footer={<>
      <button type="button" className={secondary} disabled={busy} onClick={() => setDialog(null)}>Quay lại</button>
      <button type="button" className={danger} disabled={busy || blocked.length > 0} onClick={lockClass}>{busy ? 'Đang chốt…' : 'Chốt điểm lớp'}</button>
    </>}>
      <Facts items={[["Tổng sinh viên", `${students.length}`], ["LT đã chấm", `${savedCount}`], ["Không tự đánh giá, đã hết hạn", `${effectiveStudents.filter(item => !item.confirmed && item.expired).length}`]]} />
      {blocked.length > 0 ? <>
        <NoticeBanner tone="warn" title="Chưa đủ điều kiện chốt">Cần xử lý {blocked.length} phiếu sau:</NoticeBanner>
        <ul className={styles.blockers}>{blocked.map(item => <li key={item.id}><strong>{item.name} · {item.code}</strong>
          <span>{item.confirmed ? 'SV đã xác nhận nhưng LT chưa lưu điểm.' : 'SV chưa xác nhận và còn hạn bổ sung.'}</span>
          {item.confirmed && <TextLink onClick={() => move({ screen: 'class-ballot', student: item.id })}>Mở phiếu để chấm</TextLink>}</li>)}</ul>
      </> : <p>Đã đủ điều kiện chốt điểm toàn lớp.</p>}
      <NoticeBanner tone="warn">Sau khi chốt, điểm toàn lớp sẽ bị khóa và không thể mở lại.</NoticeBanner>
    </ModalDialog>}
    {dialog === 'account' && <ModalDialog title="Chức năng tài khoản" onClose={() => setDialog(null)} footer={<button type="button" className={secondary} onClick={() => setDialog(null)}>Đóng</button>}>
      Đây là AppShell thật của M1 được dùng lại trong bản demo. Đăng nhập, đăng xuất và đổi mật khẩu không kết nối dịch vụ trong bản trình diễn này.
    </ModalDialog>}
  </AppShell>;
}

createRoot(document.getElementById('root')!).render(<App />);
