// After :app:compileDebugKotlin run "node --test tools/test-bucket-sql.mjs" with Node 22.13+ and the JDK.
// The Android SQLiteDatabase in JVM unit tests is a stub. Run the compiled statements on real SQLite.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { DatabaseSync } from 'node:sqlite'
import test from 'node:test'
import { fileURLToPath } from 'node:url'

const classes = fileURLToPath(new URL('../app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes', import.meta.url))
const fields = execFileSync('javap', ['-constants', '-classpath', classes, 'com.o2z.subidash.light.data.BucketSql'], { encoding: 'utf8' })
const sql = Object.fromEntries([...fields.matchAll(/String (\w+) = "([^"]+)";/g)].map(([, name, value]) => [name, value]))

function fixture(t) {
    const db = new DatabaseSync(':memory:')
    t.after(() => db.close())
    db.exec('CREATE TABLE buckets(time INTEGER PRIMARY KEY, fuel REAL, km REAL)')
    const insert = db.prepare(sql.ADD)
    const merge = db.prepare(sql.COMPACT)
    const remove = db.prepare(sql.DELETE_DETAILS)
    return {
        db,
        add: (time, fuel, km) => insert.run(BigInt(time), fuel, km),
        rows: () => db.prepare('SELECT time,fuel,km FROM buckets ORDER BY time').all().map(r => [r.time, r.fuel, r.km]),
        compact(from, until) {
            // Android binds Long as INTEGER. Node binds Number as REAL, which changes SQLite division.
            const bounds = [BigInt(from), BigInt(until)]
            db.exec('BEGIN')
            try {
                db.prepare('DELETE FROM buckets WHERE time < ?').run(bounds[0])
                const merged = merge.run(...bounds).changes
                const removed = remove.run(...bounds).changes
                db.exec('COMMIT')
                return [merged, removed]
            } catch (e) {
                db.exec('ROLLBACK')
                throw e
            }
        }
    }
}

test('only full slots in the retention range change, repeated maintenance writes nothing', t => {
    const { add, rows, compact } = fixture(t)
    for (let i = 0; i < 240; i++) add(i * 10000, 0.125, 1)
    assert.deepEqual(compact(10000, 1890000), [2, 118])
    const result = rows()
    assert.equal(result.length, 59 + 2 + 60)
    assert.deepEqual(result.slice(58, 62), [[590000, 0.125, 1], [600000, 7.5, 60], [1200000, 7.5, 60], [1800000, 0.125, 1]])
    assert.equal(result.reduce((sum, r) => sum + r[1], 0), 239 * 0.125)
    assert.equal(result.reduce((sum, r) => sum + r[2], 0), 239)
    assert.deepEqual(compact(10000, 1890000), [0, 0])
    assert.deepEqual(rows(), result)
})

test('late deltas survive checkpoints and the clock moving back and forward', t => {
    const { add, rows, compact } = fixture(t)
    const start = 1800000000000
    add(start + 10000, 1, 2)
    add(start + 10000, 2, 3)
    assert.deepEqual(compact(0, start + 600000), [1, 1])
    assert.deepEqual(rows(), [[start, 3, 5]])
    add(start, 4, 0)
    add(start + 30000, 0, 5)
    assert.deepEqual(compact(0, start - 3600000), [0, 0])
    assert.deepEqual(rows(), [[start, 7, 5], [start + 30000, 0, 5]])
    assert.deepEqual(compact(0, start + 3600000), [1, 1])
    assert.deepEqual(rows(), [[start, 7, 10]])
})

test('a failed detail deletion rolls back both pruning and the merge', t => {
    const { db, add, rows, compact } = fixture(t)
    add(0, 1, 2)
    add(600000, 3, 4)
    add(610000, 5, 6)
    const before = rows()
    db.exec("CREATE TRIGGER fail BEFORE DELETE ON buckets WHEN OLD.time=610000 BEGIN SELECT RAISE(ABORT,'test failure'); END")
    assert.throws(() => compact(600000, 1200000), /test failure/)
    assert.deepEqual(rows(), before)
    db.exec('DROP TRIGGER fail')
    assert.deepEqual(compact(600000, 1200000), [1, 1])
    assert.deepEqual(rows(), [[600000, 8, 10]])
})
