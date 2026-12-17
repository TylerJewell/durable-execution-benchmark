# The size of the Akka deployment. The published one for DBOS is 18 pods with 2 CPUs and 4 GiB.
APP_REPLICAS=3 APP_CPU=12 APP_MEMORY=24Gi
# 360 connections over all pods, which is the default of 20 for each of 18 pods
APP_CONNECTIONS=120
APP_OPTIONS="-Dakka.persistence.r2dbc.connection-factory.max-size=$APP_CONNECTIONS"
# One or two PostgreSQL clusters, each with its own primary and log. Two share the same three servers, and Akka splits
# its data between them by workflow ID.
DB_CLUSTERS="postgres postgres-b"
# The published storage profile: `ebs` is network disks (gp3), `local` is the servers' own NVMe disks.
DISKS=local
