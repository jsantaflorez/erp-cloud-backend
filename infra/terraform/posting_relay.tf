# C3 (2026-12-05, auditoria F2-06 / F1-16): relay of posting_requests.
#
# The modules (billing, treasury, payroll...) leave the entry they want to post
# in posting_requests, inside their own transaction. Cloud Run can have zero
# instances and bills CPU only during requests (cpu_idle), so nothing inside
# the app can run "in the background": Cloud Scheduler calls the relay
# endpoint every minute instead. The endpoint is outside /api (no user, no
# company) and is protected by the shared secret POSTING_RELAY_TOKEN, sent in
# the X-Relay-Token header (PostingRelayController). The in-app timer is off
# in prod (application-prod.properties).

resource "random_password" "posting_relay" {
  length  = 48
  special = false
}

resource "google_cloud_scheduler_job" "posting_relay" {
  name             = "erp-posting-relay"
  region           = var.region
  description      = "C3: posts the journal entries queued by the modules (posting_requests)."
  schedule         = var.posting_relay_cron
  time_zone        = var.export_time_zone
  attempt_deadline = "120s"

  # A missed minute is not retried: the next run takes whatever is still due.
  retry_config {
    retry_count = 0
  }

  http_target {
    http_method = "POST"
    uri         = "${google_cloud_run_v2_service.backend.uri}/internal/posting-relay/run"
    headers = {
      "X-Relay-Token" = random_password.posting_relay.result
    }
  }

  depends_on = [google_project_service.apis]
}

# Mail if the relay keeps failing (endpoint down, wrong token, app error):
# entries would pile up in "Pendientes por contabilizar" without anyone noticing.
resource "google_monitoring_alert_policy" "posting_relay_failed" {
  display_name = "ERP: el relé de contabilización (C3) está fallando"
  combiner     = "OR"

  conditions {
    display_name = "Cloud Scheduler erp-posting-relay con errores"
    condition_matched_log {
      filter = "resource.type=\"cloud_scheduler_job\" AND resource.labels.job_id=\"${google_cloud_scheduler_job.posting_relay.name}\" AND severity>=ERROR"
    }
  }

  notification_channels = [google_monitoring_notification_channel.email.id]

  alert_strategy {
    notification_rate_limit {
      period = "3600s"
    }
  }
}
