Encoding Profile Configuration
==============================

A workflow defines which operations are applied to media ingested into Opencast and the order of these operations. An
operation can be something general like “encode this video”. The encoding profiles then specify exactly how a media is
encoded, which filters are applied, which codecs are used and in which container these will be stored, …

Opencast comes with a set of such profiles generating files for both online playback and download. These profiles are
build to work for everyone, meaning that in most cases optimization can be done according to local needs. So modifying
these profiles or building new ones often makes sense. This document will help you modify or augment Opencast's
default encoding profiles for audio, video and still images.

If you prefer a video introduction to the topic, check out [this talk on encoding profiles and ffmpeg](https://explore.opencast.org/conferences/2020/summit/v/P0azdNWPoNj)

Default Profiles and Possible Settings
--------------------------------------

This section contains some notes about the default profiles, explaining some thoughts behind those profiles and pointing
at things you might want to change depending on your local set-up.

### A/V-Muxing: From lossless to safe

The audio/video muxing (`profile.mux-av.copy`) is applied if audio and video is sent to Opencast separately. The basic
idea behind this is, to combine these separate files into one file which can later be converted in one step.

Possible settings:

*  If you get an audio and a video file separately, it is possible to just copy the streams and put them together into a
   new file. This is very fast (you only have to copy the streams) and most importantly, it is lossless, as no
   re-encoding is done. The question is: What a/v container format can/should you use for such an operation.
*  You can try to use the video container the input video came in and just add the audio. This means that you will never
   have an unexpected video container you don't know of. I.e. if you put an .mp4 video in, it still uses and .mp4
   container after musing, etc. This might, however, lead to problems if you throw in an audio file that cannot be muxed
   in the specific container format (i.e. you have a FLAC audio file and an FLV container). This is, what Opencast
   does at the moment.
*  To circumvent the container problem, we could also use a container format which can hold almost everything (i.e. mkv)
   regardless of the input. This would mean that Opencast can handle more combinations of a/v streams but you will
   always end up with a Matroska file after muxing. Of cause, you can then encode it to mp4, etc. later on.

The safest option for muxing is to always re-encode the streams. It is far slower than re-using the existing bit
streams. It also, always means a quality loss.


Create an Encoding Profile
--------------------------

This section will help you to understand how you can modify an existing profile or create a completely new one.

Creating a new encoding profile is a matter of creating a configuration file and placing it in the encoding profiles
watch folder.

### Step 1: Encoding Profile Folder

The `<config_dir>/encoding` folder allows you to quickly augment Opencast's existing behavior, simply by modifying or
adding new configuration files. The file names should follow the pattern `*.properties`.


### Step 2: The Encoding Profile

Encoding profiles consist of a set of key-value pairs that conform to the following pattern:

    profile.<name>.<context>.<property> = <value>

For example:

    profile.mp4.http.name = Enocde Mp4 files for download

All profiles should have the following properties:

    .name
    .input  = [audio|visual|stream|image]
    .output = [audio|visual|stream|image]
    .suffix
    .ffmpeg.command

For example:

    // My audio/video encoding profile
    profile.my-av-profile.http.name           = my audio/video encoding profile
    profile.my-av-profile.http.input          = visual
    profile.my-av-profile.http.output         = visual
    profile.my-av-profile.http.suffix         = -encoded.enc
    profile.my-av-profile.http.ffmpeg.command = -i #{in.video.path} -c:v venc -c:a aenc #{out.dir}/#{out.name}#{out.suffix}

The most important part of this profile is the `ffmpeg.command`. This line specifies FFmpeg command line options using
`#{expression}` for string replacement.


### Step 3: FFmpeg

To create a new profile you have basically one task to do: Find an appropriate FFmpeg command line for whatever you want
to do. For more information about FFmpeg, its options and how you can build FFmpeg with additional functionality have a
look at the [Official FFmpeg Wiki](http://trac.ffmpeg.org/wiki). For trying out new encoding settings, just call FFmpeg
from the command line.


Analysis Before Encoding
------------------------

Some encodings need information about the input media which only another FFmpeg run can provide. The most common
example is a two-pass loudness normalization with FFmpeg's `loudnorm` filter: the first pass measures the loudness of
the input, the second pass uses these measurements to normalize the audio.

For this, an encoding profile can define an analysis command which is run before the actual encoding:

    .ffmpeg.analyze
    .ffmpeg.command.if-analyzed

The analysis command `ffmpeg.analyze` supports the same `#{expression}` replacements as `ffmpeg.command`. It must print
a JSON object, which is what `loudnorm` does with `print_format=json`. The fields of the last JSON object in the output
are then available in the encoding command as `#{analysis.<field>}`, e.g. `#{analysis.input_i}`. In addition, the
placeholder `#{if-analyzed}` is replaced with the value of `ffmpeg.command.if-analyzed`. It can be used anywhere in the
encoding command, including other conditional parts like `ffmpeg.command.if-width-or-height-geq-…`.

If no analysis result is available, `#{if-analyzed}` is simply removed from the command line and the media is encoded
without it. This happens in two cases:

* None of the input tracks has an audio stream. The analysis is not run at all.
* The analysis result contains values which are not finite numbers like `-inf` or `nan`. This is what `loudnorm`
  reports for silent audio, which cannot be normalized.

If the analysis command itself fails or does not print a JSON object, the encoding fails.

The analysis is supported by encode, mux and parallel encode jobs, which are used by most workflow operations like
`encode`. It is not supported by `multiencode`, `process-smil`, `composite` and `concat`. These operations ignore the
analysis command and log a warning if a profile defines one.

### Example: Two-Pass Loudness Normalization

The default distribution profiles normalize the audio to −16 LUFS integrated loudness with a maximum true peak of
−1.5 dBTP. This is a common target for streamed speech content. If you prefer different values, change them in both the
analysis and the encoding part. To disable the normalization, remove both keys from the profile.

    profile.my-av-profile.http.ffmpeg.analyze = -i #{in.video.path} -vn -sn -dn \
      -af loudnorm=I=-16:TP=-1.5:LRA=11:print_format=json -f null -
    profile.my-av-profile.http.ffmpeg.command.if-analyzed = \
      -af loudnorm=I=-16:TP=-1.5:LRA=11:\
        measured_I=#{analysis.input_i}:measured_TP=#{analysis.input_tp}:measured_LRA=#{analysis.input_lra}:\
        measured_thresh=#{analysis.input_thresh}:offset=#{analysis.target_offset}:linear=true \
      -ar 48000
    profile.my-av-profile.http.ffmpeg.command = -i #{in.video.path} \
      -c:v libx264 -c:a aac #{if-analyzed} #{out.dir}/#{out.name}#{out.suffix}

Things to keep in mind:

* The `loudnorm` filter internally resamples the audio to 192 kHz. Always set the output sample rate, e.g. with
  `-ar 48000`. Putting it into `if-analyzed` ensures that encodings without normalization stay unchanged.
* When encoding multiple outputs in one command, add `#{if-analyzed}` to the options of each output.
* With `linear=true`, the filter applies a simple gain if possible. If reaching the target would exceed the true peak
  limit, it falls back to dynamic normalization. This is common for quiet recordings.
* The analysis decodes the whole audio stream once more, which makes the encoding take a bit longer.
* Instead of normalizing in every distribution encoding, you can also run a single encoding early in your workflow
  which copies the video stream (`-c:v copy`) and only normalizes the audio. All later encodings then use the
  normalized media.


Using a Profile
---------------

Once defined, use your encoding profile in your workflow by setting the encoding-profile property to the profiles name:

  - id: encode
    fail-on-error: true
    exception-handler-workflow: error
    description: Encode presenter using my audio/video encoding profile
    configurations:
      - source-flavor: presenter/work
      - target-flavor: presenter/delivery
      - target-tags: captioning
      - encoding-profile: my-av-profile.http

Have a look at the [Workflow Configuration section](workflow.md) for more details about workflows and workflow
operations.
