# Contract: HTTP interface of the Akka service

The load generator's DBOS target defines these paths (`loadgen/target_dbos.go`), so it runs unmodified. Port 9000 in the production image, 9183 in dev mode. The `idempotency-key` header carries the request ID. Answers are JSON.

| Request | Workload | Answer |
|---|---|---|
| `POST /w/seq/{steps}` | W1a, W1b | The last step's 128-character string |
| `POST /w/seqRemote/{steps}` | W2a, W2b | The last step's 128-character string |
| `POST /w/fanout` | W3a | Array of 8 strings |
| `POST /in-step/w/fanout` | W3a, grouped | Array of 8 strings |
| `POST /w/fanoutLocal` | W3b | Array of 8 strings |
| `POST /w/fanoutRemote` | W4 | Array of 8 strings |
| `POST /counter/{id}/add` with `{"idx": 0-9, "delta": n}` | A1 | The counter's new value |
| `POST /Counter/{id}/get` | A1 check | Array of 10 numbers, as Restate answers it |
| `GET /checks/steps` | Step check | Step executions since the process started |
| `POST /branch/{id}` with `{"steps": n, "firstIndex": n}` | W2a, W2b, W4, called by the first process on the second | `{"value": "..."}`, the last step's string |

`steps` below 1, `idx` outside 0 to 9, and a request ID already used by the same kind of workflow for other work answer 400. A repeated request ID answers the first result.
