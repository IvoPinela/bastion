"""Turn a network scan into alerts. Pure: no I/O, no clock."""

from app.security_rules.analysis import MAX_ALERTS, analyse

__all__ = ["MAX_ALERTS", "analyse"]
