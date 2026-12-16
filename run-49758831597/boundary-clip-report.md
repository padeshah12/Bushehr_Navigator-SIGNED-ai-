## Clip report (tiles vs OSM boundary)

| zoom | tiles | outside clip | over exact boundary | expected | missing |
|---|---:|---:|---:|---:|---:|
| 0 | 1 | 0 | 1 | 0 | 0 |
| 1 | 1 | 0 | 1 | 0 | 0 |
| 2 | 1 | 0 | 1 | 0 | 0 |
| 3 | 1 | 0 | 1 | 0 | 0 |
| 4 | 1 | 0 | 1 | 0 | 0 |
| 5 | 1 | 0 | 1 | 0 | 0 |
| 6 | 2 | 0 | 2 | 2 | 0 |
| 7 | 4 | 0 | 4 | 4 | 0 |
| 8 | 7 | 0 | 7 | 7 | 0 |
| 9 | 15 | 0 | 14 | 14 | 0 |
| 10 | 46 | 0 | 44 | 44 | 0 |
| 11 | 142 | 0 | 131 | 131 | 0 |
| 12 | 482 | 0 | 439 | 439 | 0 |
| 13 | 1703 | 0 | 1536 | 1573 | 37 |
| 14 | 5559 | 0 | 4966 | 5964 | 998 |

z10 tile area outside the exact boundary (margin, sea): 52.15%
hard failures: none
