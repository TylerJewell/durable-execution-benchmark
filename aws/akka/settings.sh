# The untuned Akka deployment: the published pod layout, the published database and Akka's default settings.
APP_REPLICAS=18 APP_CPU=2 APP_MEMORY=4Gi
# More JVM options for the pods
APP_OPTIONS=""
# Whether W1a and W1b run on lanes, entities that hold many sequences each (true), or one entity per sequence
# (SEQUENTIAL_ON_LANE=false SEQUENTIAL_ON_ENTITY=true), or the workflow (both false)
SEQUENTIAL_ON_LANE=true SEQUENTIAL_ON_ENTITY=true
# How long each pod runs sequences before it reports itself ready
WARM_UP=30s
# One or two PostgreSQL clusters, each with its own primary and log. Two ("postgres postgres-b") share the same three
# servers, and Akka splits its data between them by workflow ID. They need APP_CONNECTIONS, the connections per pod.
DB_CLUSTERS="postgres"
# The published storage profile: `ebs` is network disks (gp3), `local` is the servers' own NVMe disks.
DISKS=ebs
