Consensus Building
==================

In some cases there is no obvious path to take or you might want to have reassurance for the path you want to take.
In these cases people will often need to build consensus by making proposals and eliciting responses.

We want to avoid unnecessary discussion and the creation of significant amounts of unnecessary messages that everyone in
the community needs to read. That is not to say that we want to avoid constructive discussion. This is the lifeblood of
a successful project. However, there is a shorthand notation for showing support, or otherwise, for a proposal.

Discussing Ideas
----------------

The primary place for open discussions is [GitHub Discussions](https://github.com/orgs/opencast/discussions). Other
channels like the dev meeting or Matrix are fine to discuss ideas as well. But nothing is decided by a discussion
alone. Decisions are made only by a proposal (see below) or a [formal vote](voting.md).

Sending out a Proposal
----------------------

Proposals are filed as a pull request which adds the proposal to the [proposal log](../proposal-log.md). The pull
request must be labeled `proposal` to make it easy for the community to identify that it contains an important
proposal. The rules for accepting a proposal are described in the
[lazy consensus](lazy-consensus.md#stating-lazy-consensus) documentation.

Expressing Approval or Disapproval
----------------------------------

First of all, it is important to understand that everyone is invited to express their opinion of any given action or
proposal. Opencast is a community project in which no single individual has more power than any other single individual
(except in a very few procedural situations).

The notation used is `+1`, `-1` and `0`. It is also common to see `+0` and `-0`.

So, what do these notations mean?

- `+1` means "I agree with this and will help make it happen"
- `+0` means "I agree with this but probably won't make it happen, so my opinion is not that important"
- `-0` means "I don't agree with this, but I'm offering no alternative so my opinion is not that important"
- `-1` means "I don't agree and I am offering an alternative that I am able to help implement"

Many people will use fractions to indicate the strength of their feelings, e.g. `+0.5`. Some will even indicate this is
a definite yes with something like `+1000`.

The important thing is that this is not an exact science. It is just a shorthand way of communicating strength of
feeling. The one exception is a `-1` on a proposal pull request, which is an objection that stops lazy consensus.

Consensus Building is Not Voting
--------------------------------

The confusing thing about this notation is that it is the same notation used in a [formal vote](voting.md). Knowing when
something is a vote and when it is a preference is important. It is easy to tell though: Formal votes are only held on
the committers mailing list in a thread with a subject starting with `[#vote]`. Everything else, including comments on
pull requests and in GitHub Discussions, is just an opinion. We try not to call votes, consensus building is much more
inclusive.

The reasons for this notation being common is that when someone wants to summarise a discussion thread they can mentally
add up the strength of feeling of the community and decide if there is consensus or not.

Once there is a clear consensus members of the community can proceed with the work under the [lazy consensus
](lazy-consensus.md) model.
