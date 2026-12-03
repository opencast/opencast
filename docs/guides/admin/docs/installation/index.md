Install Opencast
================

Before installing Opencast, take a look at the [requirements](server-requirements.md).

There are two supported ways of installing Opencast. Both give you a pre-built Opencast and all tools it needs, and
both are suitable for test systems as well as for production:

- **Packages** for Debian, Ubuntu and Red Hat based distributions.
  Opencast is installed and updated like any other software on the server and runs as a system service.
  Choose this if you manage your servers with the distribution's package manager.
    - [Install on Debian/Ubuntu](debs.md)
    - [Install on Red Hat Enterprise Linux, Rocky Linux, AlmaLinux, CentOS Stream](rpm-el.md)
- **Container images** for Docker, Podman or other container engines.
  Choose this if you already run services in containers, or if you want to try out Opencast on your own machine with
  a single command.
    - [Install via Containers](docker-local.md)

After the installation, continue with the [basic configuration](../configuration/basic.md).


Production Systems
------------------

An installation on a single server is fine for testing and smaller set-ups. For production systems, it is recommended
to install Opencast across multiple servers to separate the processing, management and presentation layer. That way,
users can still watch recordings unaffected, even if the processing layer is under full load:

- [Installation Across Multiple Servers](multiple-servers.md)
