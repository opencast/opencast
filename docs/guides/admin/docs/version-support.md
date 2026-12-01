Supported Versions
==================

Release Schedule
----------------

Opencast releases a new major version twice a year, in the middle of May and in the middle of November.
The exact date is set by the release managers and published in the [release notes](releasenotes.md).
Between major releases, minor releases with bug fixes come out roughly once a month.

Until Opencast 19, major releases happened in June and December.
The schedule was moved one month earlier starting with Opencast 20
([proposal](https://docs.opencast.org/develop/developer/participate/proposal-log/#shift-release-schedule-by-a-month)).


Support Period
--------------

Opencast supports the two latest major versions.
Support for a major version ends with the release of the second major version after it.
For example, Opencast 19 is supported until Opencast 21.0 is released.
This results in a support period of roughly one year for every major version.
Support, in this context, means development time: building fixes, applying them, and releasing those changes.

```mermaid
gantt
    title Example: Support of Opencast 19, 20 and 21
    dateFormat  YYYY-MM-DD
    axisFormat  %Y-%m

    section Opencast 19
    Supported        :2025-12-17, 2026-11-18

    section Opencast 20
    Supported        :2026-05-15, 2027-05-15

    section Opencast 21
    Supported        :2026-11-18, 2027-11-15
```

The chart above shows how the support periods of two consecutive major versions overlap by six months.
The support of Opencast 19 ended with the release of Opencast 21.0 on November 18, 2026.


Minor Versions
--------------

We only support the latest minor version of any given major version.
For example, once Opencast 21.1 is released, Opencast 21.0 is no longer supported.

We take care to make updates between minor versions as smooth as possible.
This means upgrades are usually very easy and it is recommended to upgrade on a regular basis.
