// Node 18+, Git. Local object database only. No checkout, fetch, index or Gradle.
import { execFileSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, lstatSync, mkdirSync, mkdtempSync, readdirSync, readFileSync,
  renameSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import assert from 'node:assert/strict'

const root = fileURLToPath(new URL('../ecu-firmware/', import.meta.url))
const lock = join(root, 'carpulse.json')
const upstream = join(root, 'upstream')
const queue = JSON.parse(readFileSync(join(root, 'carpulse-patches.json'), 'utf8'))
const adapters = JSON.parse(readFileSync(join(root, 'carpulse-adapters.json'), 'utf8'))
const [action, repo, ref, pin] = process.argv.slice(2)
const repository = 'https://github.com/surtaeff/subaru-ssm-dashboard'
const main = 'app/src/main/java/kg/forester/sg/'
const test = 'app/src/test/java/kg/forester/sg/'
// Explicit allowlist. Never compile the rest of the application or import assets.
const paths = [
  'LICENSE',
  ...['rom/RomDef', 'rom/RomSession', 'rom/RomChecksum', 'rom/RomSurface',
    'ssm/RomRaider', 'ecuflash/FlashChanges'].map(s => main + s + '.kt'),
  ...['RomEditTest', 'RomSurfaceTest', 'FlashChangesTest'].map(s => test + s + '.kt')
]
const blob = b => createHash('sha1').update('blob ' + b.length + '\0').update(b).digest('hex')
function git(...args) {
  const dir = resolve(repo).replaceAll('\\', '/')
  return execFileSync('git', ['-c', 'safe.directory=' + dir, '-C', dir, ...args],
    { maxBuffer: 16 * 1024 * 1024 })
}
const revision = name => git('rev-parse', '--verify', '--end-of-options', name + '^{commit}').toString().trim()
const existing = existsSync(lock) ? JSON.parse(readFileSync(lock)) : null
const hex = /^[0-9a-f]{40}$/
const contracts = new Map()
for (const adapter of adapters) {
  assert(adapter.area && adapter.contract && adapter.checks.length)
  for (const path of [...adapter.upstream, ...adapter.checks.filter(p => p.startsWith(test))]) {
    if (!contracts.has(path)) contracts.set(path, new Set())
    contracts.get(path).add(adapter.area)
  }
  for (const path of [...adapter.light, ...adapter.checks.filter(p => !p.startsWith(test))]) {
    assert(existsSync(join(root, '..', path)), 'Review missing Light adapter or check ' + path)
  }
}
for (const path of paths) assert(path === 'LICENSE' || contracts.has(path), 'Missing adapter entry for ' + path)

function inventory(dir, prefix = '') {
  assert(!lstatSync(dir).isSymbolicLink(), 'Unexpected link at ' + dir)
  return readdirSync(dir, { withFileTypes: true }).flatMap(e => {
    assert(!e.isSymbolicLink(), 'Unexpected link ' + e.name)
    return e.isDirectory() ? inventory(join(dir, e.name), prefix + e.name + '/') : [prefix + e.name]
  })
}
function verify(dir, manifest) {
  assert.equal(manifest.repository, repository)
  assert(hex.test(manifest.commit))
  assert.equal(manifest.license, 'GPL-3.0')
  assert.equal(manifest.notice, 'NOTICE.md')
  assert(existsSync(join(root, manifest.notice)))
  assert.deepEqual(inventory(dir).sort(), [...paths].sort(), 'Missing or unregistered vendor files')
  assert.deepEqual(manifest.files.map(f => f.path), paths)
  for (const f of manifest.files) {
    assert.equal(f.destination, 'ecu-firmware/upstream/' + f.path)
    assert(hex.test(f.blob))
    assert.equal(blob(readFileSync(join(dir, f.path))), f.localBlob, 'Local change in ' + f.path)
    if (!f.patches.length) assert.equal(f.localBlob, f.blob)
  }
}
function applyEdits(bytes, patch) {
  let text = bytes.toString('utf8')
  for (const {from, until, replace} of patch.edits) {
    const first = text.indexOf(from)
    const end = until === null ? text.length : text.indexOf(until)
    assert(first >= 0 && first === text.lastIndexOf(from) && end > first &&
      (until === null || end === text.lastIndexOf(until)), 'Ambiguous patch ' + patch.id)
    text = text.slice(0, first) + replace + text.slice(end)
  }
  return Buffer.from('// Modified by SubiDash Light 2027-01-02, see carpulse-patches.json (' + patch.id + ')\n' + text)
}
function materialize(commit, dir) {
  assert(queue.every(p => paths.includes(p.path) && p.reason && p.check && p.removeWhen))
  assert.equal(new Set(queue.map(p => p.id)).size, queue.length)
  const available = new Set(git('ls-tree', '-r', '--name-only', commit, '--', ...contracts.keys())
    .toString().trim().split('\n'))
  for (const path of contracts.keys()) assert(available.has(path), 'Review missing source ' + path)
  return paths.map(path => {
    const id = git('rev-parse', '--verify', commit + ':' + path).toString().trim()
    let bytes = git('cat-file', 'blob', id)
    assert.equal(blob(bytes), id)
    if (path === 'LICENSE') {
      const license = readFileSync(join(root, '../LICENSE'), 'utf8').replaceAll('\r\n', '\n')
      assert.equal(id, blob(Buffer.from(license)), 'Review license change before import')
    }
    const patches = queue.filter(p => p.path === path)
    for (const p of patches) {
      assert.equal(id, p.blob, 'Review patch ' + p.id + ' for changed upstream blob')
      bytes = applyEdits(bytes, p)
    }
    if (dir) {
      const file = join(dir, path)
      mkdirSync(dirname(file), {recursive: true})
      writeFileSync(file, bytes, {flag: 'wx'})
    }
    return {path, destination: 'ecu-firmware/upstream/' + path, blob: id, localBlob: blob(bytes),
      patches: patches.map(p => p.id)}
  })
}
function compare() {
  const refs = [ref, 'origin/beta/1.0', 'origin/main']
  const wip = git('for-each-ref', '--format=%(refname:short)', 'refs/remotes/origin/wip/' +
    ref.split('-').at(-1)).toString().trim()
  if (wip) refs.push(wip)
  const seen = new Set()
  console.log('Baseline', existing.ref, existing.commit)
  for (const name of refs) {
    const sha = revision(name)
    const present = git('ls-tree', '-d', '--name-only', sha, '--', main + 'rom', main + 'ecuflash')
      .toString().trim().split('\n').length === 2
    console.log(name, sha, present ? 'rom + ecuflash' : 'INCOMPLETE firmware tree')
    if (seen.has(sha)) continue
    seen.add(sha)
    // Include new files, renamed paths, indirect dependencies, build and license changes.
    const changes = git('diff', '--find-renames', '--name-status', existing.commit, sha, '--').toString()
    const affected = new Set()
    for (const line of changes.trimEnd().split('\n').filter(Boolean)) {
      const names = line.split('\t').slice(1)
      for (const path of names) for (const area of contracts.get(path) ?? []) affected.add(area)
      const area = names.some(n => paths.includes(n)) ? 'mapped' :
        names.some(n => /\/(rom|ecuflash|ssm|service|data|ui)\/|^app\/src\/(test|androidTest)/.test(n))
          ? 'integration' : 'other'
      console.log(area, line)
    }
    for (const area of affected) console.log('Review:', area)
  }
}
function publish() {
  assert(hex.test(pin) && revision(ref) === pin, 'Pass a reviewed ref and its full commit SHA')
  if (existing) verify(upstream, existing)
  else assert(!existsSync(upstream), 'Refusing to replace an unregistered copy')
  const stage = mkdtempSync(join(root, '.carpulse-'))
  const next = join(stage, 'new')
  const previous = join(stage, 'previous')
  let keep = false
  try {
    const files = materialize(pin, next)
    const manifest = {repository, ref, commit: pin, license: 'GPL-3.0', notice: 'NOTICE.md', files}
    verify(next, manifest)
    const output = join(stage, 'carpulse.json')
    writeFileSync(output, JSON.stringify(manifest, null, 2) + '\n')
    if (existing) {
      assert.deepEqual(JSON.parse(readFileSync(lock)), existing, 'Manifest changed during import')
      verify(upstream, existing)
      renameSync(upstream, previous)
    }
    try {
      renameSync(next, upstream)
      renameSync(output, lock)
    } catch (error) {
      keep = true
      if (!existsSync(next)) renameSync(upstream, next)
      if (existing) renameSync(previous, upstream)
      keep = false
      throw error
    }
    console.log('Imported', files.length, 'files from', pin)
  } finally {
    if (keep) console.error('Recover previous snapshot in', stage)
    else rmSync(stage, {recursive: true, force: true})
  }
}

if (action === 'verify' && existing) {
  verify(upstream, existing)
  if (repo) assert.deepEqual(materialize(existing.commit), existing.files, 'Snapshot differs from source + patches')
  console.log('Verified', paths.length, 'files at', existing.commit)
} else if (action === 'compare' && existing && repo && ref) compare()
else if (action === 'import' && repo && ref && pin) publish()
else throw Error('node tools/carpulse.mjs verify [clone] | compare clone ref | import clone ref fullSHA')
