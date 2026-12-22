Apply Theme Workflow Operation
==============================

ID: `apply-theme`

Description
-----------

The apply theme operation applies the theme of the series of an event to the tracks of the event. Themes are managed
in the admin interface and assigned to series. A theme can define:

- a **bumper** video, which is added in front of the recording,
- a **title slide**, which shows metadata of the event and is added after the bumper,
- a **trailer** video, which is added after the recording,
- a **watermark** image, which is rendered into the recording.

The operation creates one target element for each selected source track. What it does depends on the theme:

- If the event has no series, if the series has no theme, or if the theme has no active feature, each source track is
  copied to the target flavor unchanged. The copy refers to the same file. No media is processed.
- If the source tracks contain no video, the tracks are copied unchanged as well. Themes are not applied to audio-only
  events.
- Otherwise, the theme is applied to every video track:
    1. The watermark is rendered into the video.
    2. Bumper, title slide, video and trailer are joined. The result has the resolution and frame rate of the video.
    3. WebVTT subtitle tracks, e.g. captions and chapters, are shifted by the combined length of bumper and title slide,
       so that they stay in sync with the themed video.

  Audio-only tracks next to video tracks are copied unchanged.

The title slide is rendered from the metadata of the event with an XSL stylesheet, the same way as the
[cover image operation](coverimage-woh.md) does. Its background is the image uploaded for the theme. If there is
none, the background is taken from a frame of the video, preferring the presentation track.

The source tracks stay in the media package. The target elements keep the tags of their source tracks, and
`target-tags` is applied on top of them.

The operation fails if the theme of the series cannot be applied, for example:

- the series references a theme which does not exist,
- the bumper, trailer or watermark of the theme is active but has no file, or the file cannot be found,
- the video of the bumper or trailer cannot be read.

Parameter Table
---------------

| Configuration Key                  | Required | Default                                         | Description                                                              |
|------------------------------------|----------|-------------------------------------------------|--------------------------------------------------------------------------|
| source-flavors                     | yes      |                                                 | Flavors of the tracks to apply the theme to, e.g. `*/trimmed`            |
| target-flavor                      | yes      |                                                 | Flavor of the resulting tracks, e.g. `*/themed`                          |
| target-tags                        | no       |                                                 | Tags to apply to the resulting tracks                                    |
| concat-encoding-profile            | no       | `concat.work`                                   | Encoding profile for joining bumper, title slide, video and trailer      |
| watermark-encoding-profile         | no       | `composite.http`                                | Encoding profile for rendering the watermark into the video              |
| title-slide-image-encoding-profile | no       | `player-preview.http`                           | Encoding profile for taking the title slide background from the video    |
| title-slide-video-encoding-profile | no       | `image-movie.work`                              | Encoding profile for turning the title slide into a video                |
| title-slide-duration               | no       | `5`                                             | Duration of the title slide in seconds                                   |
| title-slide-stylesheet             | no       | `file://${karaf.etc}/branding/coverimage.xsl`   | XSL stylesheet for rendering the title slide                             |
| title-slide-width                  | no       | `1920`                                          | Width of the title slide image in pixels                                 |
| title-slide-height                 | no       | `1080`                                          | Height of the title slide image in pixels                                |

Operation Example
-----------------

```yaml
- id: apply-theme
  description: Applying the series theme
  configurations:
    - source-flavors: '*/trimmed'
    - target-flavor: '*/themed'
```

With the configuration above, `presenter/trimmed` becomes `presenter/themed` and `captions/trimmed` becomes
`captions/themed`.
