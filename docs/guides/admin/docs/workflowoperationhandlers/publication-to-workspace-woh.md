# Publication to Workspace Workflow Operation

ID: `publication-channel-to-workspace`

## Description

The Publication to Workspace operation copies elements of a publication channel into the media package. This way, one
can work with published elements without re-encoding them.

For every selected track, attachment and catalog of the publication, a copy with a new identifier is added to the media
package, and its file is copied into the working file repository. The publication itself is not modified. The copies
are independent of it: target tags only change the copies, and retracting the publication later in the workflow does
not affect them.

Only files can be copied. If a selected track is a stream (e.g. HLS or RTMP) or a live stream, the operation fails
before copying anything. Use `source-tags` or `source-flavors` to select only downloadable elements, e.g.
`source-tags: engage-download`.

Tags and flavors work as alternatives: an element is copied if it matches any of the flavors or any of the tags.

## Parameter Table

|Configuration Key  |Example           |Description                                                             |
|-------------------|------------------|------------------------------------------------------------------------|
|source-channel     |engage-player     |The publication channel to copy from                                    |
|source-flavors     |presenter/delivery|Comma-separated list of flavors identifying elements to copy            |
|source-tags        |engage-download   |Comma-separated list of tags identifying elements to copy               |
|target-tags        |-engage-download,+temp|Comma-separated list of tags to apply to the copies. Tags prefixed with `+` are added, tags prefixed with `-` are removed. Without any prefix, the tags replace the tags of the copies.|

If the media package has no publication on the source channel, the operation is skipped.

## Operation Example

```yaml
  - id: publication-channel-to-workspace
    description: Copy published videos to the workspace
    configurations:
      - source-channel: engage-player
      - source-tags: engage-download
      - target-tags: -engage-download,-engage-streaming,+temp
```
