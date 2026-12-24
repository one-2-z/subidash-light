# OBDb: Subaru signal sets

Source: OBDb (Open Basic Diagnostics database), https://github.com/OBDb, the per-model repositories
`OBDb/Subaru*`. Data by OBDb volunteers, licensed CC BY-SA 4.0 (see `OBDb_LICENSE.txt`,
https://creativecommons.org/licenses/by-sa/4.0/). Extracted 2026-12-20 with `tools/obdb_extract.py`:
converted to tables, nothing added; every file names its repository and commit.

Each value is the answer to a diagnostic request `mode pid` (22 = ReadDataByIdentifier, 21 = ReadDataByLocalIdentifier)
sent to `tx`, answered from `rx`: value = (raw * mul / div) + add, raw is `bits` bits at bit `bix`.
`years` is the source's own filter, copied as is.

- `ALL_subaru_signals.csv`: every model in one table (`model` column).
- `<model>/obdb_<model>_signals.{csv,json}`: one model; `obdb_<model>.md`: the same to read.
- `<model>/source.signalset.json`, `generations.yaml`: the source files as they are.

| Model | Signals | Requests |
|---|---|---|
| _common (OBDb/Subaru) | 374 | 297 |
| impreza | 232 | 210 |
| wrx | 226 | 184 |
| legacy | 211 | 181 |
| outback | 207 | 177 |
| ascent | 206 | 176 |
| forester | 203 | 181 |
| crosstrek | 191 | 161 |
| brz | 148 | 122 |
| solterra | 103 | 71 |
| tribeca | 70 | 56 |

`OBDb/Subaru-Baja` and `OBDb/Subaru-WRX-STI` hold no signal set yet (empty `default.json`).
