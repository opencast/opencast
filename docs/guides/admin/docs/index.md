Opencast {{ opencast_major_version() }} Administration Guide
============================================================

Welcome to the Opencast Universe! Opencast is an open-source enterprise level lecture recording system. The core of the
system delivers functionality for scheduling, media encoding, editing and content delivery. For lecture capture,
Opencast third party appliances are available. An awesome community provides new features and support.

Opencast contains everything you need for scheduling captures, trimming, captioning, and conversion of output media to
several formats. It can be deployed on one (all-in-one deployment) or many (distributed deployment) Linux servers so
your Opencast installation can grow with the needs of your institution.

This guide describes Opencast {{ opencast_major_version() }}.


First Steps
-----------

If you are new to Opencast, follow these steps:

1. **Install Opencast.**
   Check the [requirements](installation/server-requirements.md), then
   [choose an installation method](installation/index.md): packages for Debian/Ubuntu and RHEL/Rocky/AlmaLinux, or
   container images.
2. **Do the basic configuration.**
   Set the server URL and credentials in the [basic configuration](configuration/basic.md), set up a
   [database](configuration/database.md) and [HTTPS](configuration/https/index.md), and configure your
   [firewall](configuration/firewall.md).
3. **Go to production.**
   For production systems, [install Opencast across multiple servers](installation/multiple-servers.md).

Please also consider [registering your Opencast instance](registration.md)!


Adapting Opencast
-----------------

Once Opencast is running, the [configuration guides](configuration/index.md) help you to adapt it to your needs, for
example to connect your user management, to set up transcription or to publish to other platforms.

Media is processed by workflows. The [workflow guide](configuration/workflow.md) explains how they work, and the
[operation reference](workflowoperationhandlers/index.md) describes every available workflow operation.


Existing Installations
----------------------

If you are already running Opencast and want to upgrade to Opencast {{ opencast_major_version() }}, take a look at:

* [Release Notes](releasenotes.md)
* [Upgrade Guide](upgrade.md)
* [Changelog](changelog/opencast-{{ opencast_major_version() }}.md)

For information about which versions of Opencast are currently supported, please see
[Version Support](version-support.md).
