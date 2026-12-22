import assert from 'node:assert/strict';

export async function fillAttendance(page, roster, expected) {
  const table = page.getByRole('table', { name: 'Danh sách điểm danh', exact: true });
  const statuses = new Map(expected);
  await table.waitFor();
  const pageSize = await table.locator('tbody tr').count();
  assert.ok(pageSize > 0);
  for (const [index, row] of roster.entries()) {
    if (index && index % pageSize === 0) await page.getByRole('button', { name: 'Trang sau', exact: true }).click();
    const tr = table.getByRole('row').filter({ has: page.getByRole('cell', { name: row.studentCode, exact: true }) });
    await tr.getByRole('combobox').selectOption(statuses.get(row.ballotId));
  }
}

export function matchesScores(detail, column, first, rest) {
  const criteria = detail.form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING'));
  const values = new Map(detail.scores.map(row => [row.criterionId, row[column]]));
  return criteria.length > 0 && criteria.length === values.size && values.size === detail.scores.length
    && criteria.every((row, index) => values.get(row.criterionId) === (index === 0 ? first : rest));
}

function checkFixture(marker, manifest, scope) {
  assert.equal(marker.version, 1);
  assert.equal(marker.root, manifest.root);
  assert.equal(marker.databaseGuid, manifest.databaseGuid);
  assert.equal(marker.manifestScope, scope);
}

export function checkM2Resume(marker, manifest, scope, runnerHash) {
  checkFixture(marker, manifest, scope);
  assert.notEqual(marker.phase, 'FINISHED_PASS');
  assert.equal(marker.sourceHead, manifest.sourceHead, 'Acceptance HEAD changed. Keep previous evidence separate.');
  assert.equal(marker.applicationHash, manifest.applicationHash, 'Acceptance application changed. Keep previous evidence separate.');
  assert.equal(marker.runnerHash, runnerHash, 'Acceptance runner changed. Keep previous evidence separate.');
}

// Denial and replay checks have no observable state change. Only the HTTP
// response can prove them, so these commands omit the GET proof.
export async function runM2Command(state, id, persist, send, proof) {
  if (state.commands.includes(id)) return;
  if (state.pending) {
    assert.equal(state.pending, id, 'Another command is unresolved; reconcile the private marker first.');
    assert.ok(proof, 'Missing HTTP response evidence. Reconcile the pending check manually.');
    assert.equal(await proof(), true, 'Uncertain command is not proven committed; inspect server state before retry.');
  } else {
    state.pending = id; await persist(); await send();
    if (proof) assert.equal(await proof(), true, 'The server did not expose the expected committed result.');
  }
  state.commands.push(id); state.pending = null; await persist();
}

export function checkM2Verification(marker, manifest, scope, draft) {
  checkFixture(marker, manifest, scope);
  assert.equal(marker.phase, 'FINISHED_PASS');
  assert.equal(marker.pending, null);
  assert.ok(draft.classLockedAt);
  assert.equal(draft.selfConfirmed, false);
  assert.equal(draft.draftTotal, '2.4');
}
