# Quickstart: Durable Execution Benchmark

Needs Docker, Java 25, Maven, Go and Python 3, and a clone of `github.com/restatedev/durable-execution-benchmark` at `33562be`. Commands run in Git Bash from `durable-execution/`; `$REPO` is the clone, `$LOADGEN` a folder for the load generator.

```shell
# Build the load generator, Restate's application and the Akka service
(cd $REPO/loadgen && CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -o $LOADGEN/loadgen .)
docker build -t bench-restate-app $REPO/restate
mvn verify
mvn install -DskipTests -Pstandalone

# One cell
py -3 bench/compare.py $LOADGEN results/try w1a akka-memory 10 25 50 100

# Every workload on every cell. Run it again to continue after an interruption.
bash bench/run-all.sh $LOADGEN results/full 10 25 50 100 250 500 1000 1500 2000 3000 4000 6000

# The report
py -3 bench/report.py results/full
```

Keep the laptop plugged in, awake and otherwise idle. Other work changes the results.
