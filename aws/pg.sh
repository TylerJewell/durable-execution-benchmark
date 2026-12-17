aws eks update-kubeconfig --name bench-eks --alias bench >/dev/null
L=$(kubectl -n dbos get endpoints postgres -o jsonpath='{.metadata.annotations.leader}')
s() { kubectl -n dbos exec $L -c postgres -- psql -U postgres -h localhost -d bench -qAt -F ' | ' -c "$1"; }
s "select name, setting, unit from pg_settings where name in ('shared_buffers','wal_buffers','max_wal_size','checkpoint_timeout','commit_delay','commit_siblings','synchronous_commit','wal_compression','full_page_writes','wal_sync_method','autovacuum_naptime','autovacuum_vacuum_insert_scale_factor','io_method','max_connections','wal_level','huge_pages','wal_init_zero','wal_recycle','track_wal_io_timing','fsync','autovacuum_vacuum_cost_limit','max_wal_senders','wal_writer_delay') order by 1"
W="select now()::time(0), wal_records, wal_fpi, wal_bytes, wal_buffers_full from pg_stat_wal"
IO="select writes, fsyncs, write_bytes from pg_stat_io where object='wal' and backend_type='client backend' and context='normal'"
X="select xact_commit from pg_stat_database where datname='bench'"
s "$W"; s "$IO"; s "$X"; sleep 20; s "$W"; s "$IO"; s "$X"
echo waits; for i in 1 2 3 4 5 6 7 8; do s "select wait_event_type||':'||wait_event from pg_stat_activity where datname='bench' and state='active' and pid<>pg_backend_pid()"; sleep 1; done | sort | uniq -c | sort -rn | head -12
s "select application_name, sync_state, write_lag, flush_lag, replay_lag from pg_stat_replication"
s "select num_timed, num_requested, write_time, sync_time from pg_stat_checkpointer"
s "select indexrelname, pg_size_pretty(pg_relation_size(indexrelid)) from pg_stat_user_indexes"
