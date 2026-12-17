# The shutdown that works without this machine: one schedule per node group deletes it at the deadline.
# usage: deadline.sh set <hours> | test | clear
. /app/aws/prepare.sh
ROLE=bench-deadline GROUP=bench-deadline
groups() { for p in restate postgres; do for z in az1 az2 az4; do echo "bench-$p-$z"; done; done
  for s in restate dbos; do echo "bench-apps-$s"; echo "bench-loadgen-$s"; done; echo bench-infra-az1; echo bench-infra-az2; }
schedule() { # schedule <name> <node group> <seconds from now>
  aws scheduler create-schedule --group-name $GROUP --name "$1" --flexible-time-window Mode=OFF --action-after-completion DELETE \
    --schedule-expression "at($(date -u -d "+$3 seconds" +%Y-%m-%dT%H:%M:%S))" \
    --target "$(jq -n --arg r "$ARN" --arg g "$2" '{Arn: "arn:aws:scheduler:::aws-sdk:eks:deleteNodegroup", RoleArn: $r,
      Input: ({ClusterName: "bench-eks", NodegroupName: $g} | tojson), RetryPolicy: {MaximumRetryAttempts: 20, MaximumEventAgeInSeconds: 7200}}')" >/dev/null; }
clear_schedules() {
  aws scheduler delete-schedule-group --name $GROUP 2>/dev/null || true
  for _ in $(seq 60); do aws scheduler get-schedule-group --name $GROUP >/dev/null 2>&1 || return 0; sleep 5; done
}
setup() {
  aws iam get-role --role-name $ROLE >/dev/null 2>&1 || { aws iam create-role --role-name $ROLE --tags Key=bench,Value=durable-exec \
    --assume-role-policy-document '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"scheduler.amazonaws.com"},"Action":"sts:AssumeRole"}]}' >/dev/null; sleep 15; }
  aws iam put-role-policy --role-name $ROLE --policy-name delete --policy-document \
    '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Action":["eks:DeleteNodegroup","eks:DescribeNodegroup"],"Resource":"arn:aws:eks:us-east-1:*:nodegroup/bench-eks/*"}]}'
  ARN="$(aws iam get-role --role-name $ROLE --query Role.Arn --output text)"
  aws scheduler create-schedule-group --name $GROUP --tags Key=bench,Value=durable-exec >/dev/null
}
case "$1" in
  set) clear_schedules; setup; for g in $(groups); do schedule "$g" "$g" $(($2 * 3600)); done
    aws scheduler list-schedules --group-name $GROUP --query 'length(Schedules)'; date -u -d "+$2 hours" "+deadline %F %T UTC" | tee "$STATE/deadline" ;;
  test) clear_schedules; setup; schedule test bench-does-not-exist 90; log "fires in 90 s"; sleep 330
    aws cloudtrail lookup-events --lookup-attributes AttributeKey=EventName,AttributeValue=DeleteNodegroup --max-results 3 --query 'Events[].CloudTrailEvent' --output json |
      jq -r '.[] | fromjson | "\(.eventTime) \(.errorCode) \(.requestParameters | tostring)"' ;;
  clear) clear_schedules; aws iam delete-role-policy --role-name $ROLE --policy-name delete 2>/dev/null || true; aws iam delete-role --role-name $ROLE 2>/dev/null || true ;;
esac
