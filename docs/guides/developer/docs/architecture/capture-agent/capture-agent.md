# What is a Capture Agent

A Capture Agent (also widely known as a CA) is a system which captures one or more inputs and sends (ingests) that
captured data to your Opencast core for further processing.  This is a deliberately vague definition because Opencast
is an open system by default: Anyone can build a capture agent, and as long as it understands how to interact with
Opencast properly it is, by definition, a CA.

There are two major versions of the capture agent API.  If you are implementing a new capture agent, use
[CA API 2.x](2x/capture-agent.md).  Older capture agents used [CA API 1.x](1x/capture-agent.md), which is still
supported but should not be the basis of new development.
