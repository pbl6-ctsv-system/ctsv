const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');

const root = process.env.MGHP_ANALYZER_TEST_ROOT;
if (!root || !path.resolve(root).toLowerCase().startsWith('d:\\ctsv-test-artifacts\\mghp\\')) {
  throw new Error('Set MGHP_ANALYZER_TEST_ROOT to the task-owned D: artifact directory');
}
const start = 1700000000;
const header = 'metric_name,timestamp,metric_value,error_code,method,name,scenario,status,extra_tags,metadata';
function csv(value) {
  const text = String(value ?? '');
  return /[",\n]/.test(text) ? '"' + text.replaceAll('"', '""') + '"' : text;
}
function sample(metric, second, value, tags = '', name = 'GET /example,quoted') {
  return [metric, start + second, value, '', '', name, '', '', tags, ''].map(csv).join(',');
}
function fixture(mode, rows, resources = []) {
  fs.mkdirSync(root, { recursive: true });
  const directory = fs.mkdtempSync(path.join(root, 'analyzer-golden-'));
  fs.writeFileSync(path.join(directory, 'ready.json'), JSON.stringify({ mode, database: 'ctsv_mghp_quality_test', profile: 'ANALYZER-GOLDEN', cases: [] }));
  fs.writeFileSync(path.join(directory, 'execution.json'), JSON.stringify({ loadWindowSeconds: mode === 'stress' ? 900 : 600 }));
  fs.writeFileSync(path.join(directory, 'metrics.csv'), [header, sample('mghp_wall_clock', 0, start * 1000), ...rows].join('\n'));
  fs.writeFileSync(path.join(directory, 'resources.jsonl'), resources.map(row => JSON.stringify(row)).join('\n'));
  execFileSync(process.execPath, [path.join(__dirname, 'Analyze-MghpK6.cjs'), 'analyze', directory], { stdio: 'pipe' });
  return JSON.parse(fs.readFileSync(path.join(directory, 'analysis.json'), 'utf8'));
}

test('golden CSV preserves milliseconds, fixed stage duration and separation from drain', () => {
  const tags = 'stage=stress_100&role=student&kind=read';
  const result = fixture('stress', [
    sample('mghp_latency', 361, 10, tags), sample('mghp_latency', 362, 30, tags),
    sample('mghp_latency', 950, 999999, 'stage=drain&role=student&kind=read'),
    sample('mghp_requests', 361, 1, tags), sample('mghp_requests', 362, 1, tags),
    sample('mghp_successful_requests', 361, 1, tags), sample('vus', 400, 101),
  ]);
  assert.equal(result.stages.stress_100.latencies.student_read.p95, 29);
  assert.equal(result.stages.stress_100.windowSeconds, 420);
  assert.equal(result.stages.stress_100.observedRps, 2 / 420);
  assert.equal(result.stages.stress_100.successfulRps, 1 / 420);
  assert.equal(result.observedPeakActiveVus, 101);
  assert.ok(Object.keys(result.byApi).some(name => name.includes('/example,quoted')));
  assert.equal(result.acceptance.state, 'NOT VERIFIED'); // No DB/end-of-run evidence was supplied.
});

function recoveryFixture(errorValue, actualDrop = 320, leaveAt = Infinity) {
  const tags = 'stage=spike_recovery&role=student&kind=read';
  const rows = [sample('vus', 260, 201)];
  const resources = [];
  const stop = Math.min(600, Math.max(450, actualDrop + 130));
  for (let second = 320; second <= stop; second++) {
    rows.push(sample('vus', second, second < actualDrop ? 201 : second >= leaveAt ? 1 : 101));
    rows.push(sample('mghp_latency', second, 20, tags));
    rows.push(sample('mghp_unexpected_errors', second, errorValue, tags));
    if (second % 5 === 0) resources.push({ utc: new Date((start + second) * 1000).toISOString(), cpuPercent: 10,
      ramPercent: 60, cFreeBytes: 9 * 2 ** 30, diskReadMs: second === 320 ? -1 : 2,
      diskWriteMs: 3, processes: [] });
  }
  return fixture('spike', rows, resources);
}

test('enough measured recovery windows with continuing errors is FAIL, not missing evidence', () => {
  const result = recoveryFixture(1);
  const recovery = result.acceptance.gates.find(gate => gate.name === 'recovery');
  assert.equal(result.recoveryWindows, 10);
  assert.equal(recovery.state, 'FAIL');
  assert.equal(recovery.actual, '>120 seconds');
  assert.equal(result.resources.invalidDiskSamples, 1);
  assert.equal(result.resources.diskReadMs.mean, 2);
});

test('a stable 30-second window after the spike proves a measured 30-second recovery', () => {
  const result = recoveryFixture(0);
  assert.equal(result.recoverySeconds, 30);
  assert.equal(result.acceptance.gates.find(gate => gate.name === 'recovery').state, 'PASS');
});

test('in-flight VU grace shifts the recovery clock to the actual decrease, not the planned target', () => {
  const result = recoveryFixture(0, 440);
  assert.equal(result.observedReturnTo101Second, 440);
  assert.equal(result.recoverySeconds, 30);
});

test('a load that drops below 100 before a stable window does not prove recovery at 100', () => {
  const result = recoveryFixture(0, 320, 330);
  assert.equal(result.recoverySeconds, null);
  assert.equal(result.acceptance.gates.find(gate => gate.name === 'recovery').state, 'NOT VERIFIED');
});
