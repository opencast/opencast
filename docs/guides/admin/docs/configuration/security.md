Security Configuration
======================

This document will help you configure the Opencast security policy.

## Introduction

Opencast service endpoints and user interfaces are secured by default using a set of servlet filters. The following
diagram illustrates the flow of an HTTP request and response through these filters.

![Diagram](security1.png)

The Spring Security filters used here are very powerful, but are also somewhat complicated. Please familiarize yourself
with the basic concepts and vocabulary described in the Spring Security documentation, then edit the xml files in
`etc/security`, as described below.

## Configure Access

To configure access roles and URL patterns for a tenant, modify `etc/security/<tenant_identifier.xml>`.
If you are not hosting multiple tenants on your Opencast server or cluster,
all configuration should be done in `mh_default_org.xml`.

Some examples:

    <!-- Allow anonymous access to the welcome.html URLs -->
    <sec:intercept-url pattern='/welcome.html' access='ROLE_ANONYMOUS,ROLE_USER'/>

    <!-- Allow anonymous GET to the search service, but not POST or PUT -->
    <sec:intercept-url pattern='/search/**' method="GET" access='ROLE_ANONYMOUS,ROLE_USER' />

    <!-- Allow users with the admin role to do anything -->
    <sec:intercept-url pattern='/**' access='ROLE_ADMIN'/>

## Authentication Provider

Opencast specifies an AuthenticationProvider by default, using a UserDetailService that is obtained from the OSGI
service registry.

You can use this simple provider as is, loading users into the `oc_user` and `oc_role` database tables, and specifying
an administrative username and password in `custom.properties`:

    org.opencastproject.security.digest.user=opencast_system_account
    org.opencastproject.security.digest.pass=CHANGE_ME

## User and Role Providers

Opencast allows user and role information to be supplied from external systems through user and role providers.
Four user providers are available by default:

* LDAP User Provider, described in [LDAP Security and Authorization](security.ldap.md)
* [Sakai User Provider](security.user.sakai.md)
* [Moodle User Provider](security.user.moodle.md)
* [Brightspace D2L User Provider](security.user.brightspace.md)
* [Canvas LMS User Provider](security.user.canvas.md)

The set of user and role providers can be configured. If you do not want to keep users and passwords in Opencast's
database, you can replace the JpaUserAndRoleProvider with the LdapUserProvider by replacing the
userdirectory-jpa jar with the userdirectory-ldap jar.

## Limit Logins to Networks

Logging in to Opencast can be limited to certain networks, separately for each of these login mechanisms:

- HTTP Basic authentication
- HTTP Digest authentication
- the login form
- the remember-me cookie, which logs users in again once their session has expired

By default, none of them is limited and all mechanisms can be used from all networks.

The networks are configured per tenant in `etc/security/<tenant_identifier>.xml`. Each setting takes a comma separated
list of IP addresses and CIDR ranges, which may be IPv4 or IPv6. The settings for Basic authentication, Digest
authentication and the login form belong to the `authenticationNetworkFilter`:

    <bean id="authenticationNetworkFilter" class="org.opencastproject.kernel.security.AuthenticationNetworkFilter">
      <property name="basicNetworks" value="10.0.0.0/8, 2001:db8::/32" />
      <property name="digestNetworks" value="10.0.0.0/8, 2001:db8::/32" />
      <property name="formNetworks" value="10.0.0.0/8, 2001:db8::/32" />
    </bean>

The setting for the remember-me cookie belongs to the `rememberMeServices`:

    <bean id="rememberMeServices" class="org.opencastproject.kernel.security.SystemTokenBasedRememberMeService">
      …
      <property name="networks" value="10.0.0.0/8, 2001:db8::/32" />
    </bean>

Leaving a setting out or setting it to an empty value allows the mechanism from all networks. An entry which is not an
IP address or CIDR range is treated as an error: Opencast then refuses to load the security configuration of that
tenant and rejects all requests to it until the configuration is fixed.

A login attempt using Basic authentication, Digest authentication or the login form from an address outside of the
configured networks is rejected with a `403 Forbidden` response and logged. This also applies to requests which
carry a valid session but still send an `Authorization` header using Basic or Digest authentication. A remember-me
cookie sent from outside of the configured networks is ignored. It is not deleted, so that it works again once the
user is back in one of the networks.

Things to be aware of:

- **Digest authentication is used by Opencast itself.** The nodes of a cluster talk to each other using Digest
  authentication, and so do capture agents. The list of networks for Digest authentication needs to contain all
  Opencast nodes and all capture agents. Otherwise, the cluster stops working.
- **Opencast needs to know the real client address.** If Opencast is running behind a reverse proxy, the
  [trusted proxies](trusted-proxies.md) need to be configured correctly. If the proxy is not trusted, all requests
  appear to come from the proxy itself. If hosts other than your proxies are trusted, clients can pretend to be in any
  network. Note that the default list of trusted proxies contains all private address ranges. Clients with an address
  from these ranges are then taken for proxies as well and Opencast sees the address of your actual proxy instead of
  theirs. If you want to allow or lock out such networks, limit the trusted proxies to the addresses of your proxies.
- **Sessions are not limited.** This is about logging in only. Once a user has logged in from an allowed network, the
  session continues to work from everywhere until it expires.
- **Other login mechanisms are not limited.** This includes CAS, Shibboleth, JWT and LTI.
- **Custom security configurations need to be updated.** If you are using your own copy of the security
  configuration, add the `authenticationNetworkFilter` bean and the `<sec:custom-filter after="LOGOUT_FILTER"
  ref="authenticationNetworkFilter" />` line from the `mh_default_org.xml` shipped with Opencast before using these
  settings. The setting for the remember-me cookie works without this.

## Further Authentication Configuration

* [Configure Central Authentication Service (CAS)](security.cas.md)
* [Configure LDAP Authentication and Authorization](security.ldap.md)
* [Configure Authentication and Authorization Infrastructure (AAI)](security.aai.md)
* [Configure JWT-based Authentication and Authorization (e.g. for OIDC)](security.jwt.md)
