# ActiveOBD 3.8.6 — индекс learning/ignition/knock-related scalar records

Структурированный индекс: `docs/activeobd-catalog-export-2026-12-26/activeobd-learning-related-scalar-index-3_8_6.json`.

Это производная выборка по названиям из двух исходных каталогов: **31 SSM2 record и 9 SSM4 records**. Сохранены исходные record keys и descriptor metadata, без попытки объединить разные адресные пространства.

В выборку входят Air/Fuel Learning #1–#4, FLKC, IAM, Knock Correction Advance, Learned Ignition Timing, injection learning records, VVT/ISC learning values и другие совпадения по `Learning`/`Ignition`/`Knock`.

Важно:

- Это индекс отдельных scalar descriptors, а не каталог многомерных Learning Tables.
- Нет доказанной общей RAM base, осей, геометрии матрицы или table decoder.
- Не приравнивать Knock Correction Advance, FLKC, SSM4 Knocking Correction и Learned Ignition Timing друг к другу.
- Совпадение по названию не доказывает поддержку конкретным ROM или фактическое чтение в каждой сессии.

Первичные источники — `activeobd_ssm2_catalog_3_8_6.json` и `activeobd_ssm4_catalog_3_8_6.json`. Этот файл не заменяет их и не является новым оригинальным embedded catalog.
