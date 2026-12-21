# The untuned Akka deployment: the published pod layout, the published database and Akka's default settings.
APP_REPLICAS=18 APP_CPU=2 APP_MEMORY=4Gi
# More JVM options for the pods
APP_OPTIONS=""
# Whether W1a and W1b run on the entity (true) or the workflow (false)
SEQUENTIAL_ON_ENTITY=true
# One or two PostgreSQL clusters, each with its own primary and log. Two ("postgres postgres-b") share the same three
# servers, and Akka splits its data between them by workflow ID. They need APP_CONNECTIONS, the connections per pod.
DB_CLUSTERS="postgres"
# The published storage profile: `ebs` is network disks (gp3), `local` is the servers' own NVMe disks.
DISKS=ebs
