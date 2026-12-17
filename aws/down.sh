# Copies the results here, deletes everything this folder's scripts created, and lists what is left (nothing, if it worked).
. /app/aws/prepare.sh
STACKS=""
. /app/aws/terraform-vars.sh
aws s3 sync --only-show-errors "s3://bench-durable-results-$ACCOUNT" /app/results/aws || log "no results copied"
cd /published
if aws eks update-kubeconfig --name bench-eks --alias bench >/dev/null 2>&1; then
  # volumes belong to Kubernetes, not to Terraform, so they go first
  kubectl delete restatecluster --all --timeout=10m || true
  bash dbos/setup/dbos.sh uninstall || true
  kubectl delete ns monitoring buildkit --timeout=10m || true
  for _ in $(seq 60); do [ -z "$(kubectl get pv -o name)" ] && break; sleep 5; done
fi
tf init -input=false >/dev/null
tf destroy -input=false -auto-approve -var-file="$STATE/bench.tfvars"
for v in $(aws ec2 describe-volumes --filters Name=tag:bench,Values=durable-exec Name=status,Values=available --query 'Volumes[].VolumeId' --output text); do
  aws ec2 delete-volume --volume-id "$v"; done
bash "$AWS_DIR/deadline.sh" clear
log "still tagged bench=durable-exec:"
aws resourcegroupstaggingapi get-resources --tag-filters Key=bench,Values=durable-exec --query 'ResourceTagMappingList[].ResourceARN' --output text
aws ec2 describe-instances --filters Name=instance-state-name,Values=pending,running,stopping,stopped --query 'Reservations[].Instances[].InstanceId' --output text
aws ec2 describe-volumes --query 'Volumes[].[VolumeId,State]' --output text
