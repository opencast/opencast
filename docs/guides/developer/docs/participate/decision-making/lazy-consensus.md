Lazy Consensus
==============

The concept of "Lazy Consensus" is very important in our project. Lazy Consensus means that when you are convinced that
you know what the community would like to see happen you can simply assume that you already have consensus and get on
with the work. You do not have to insist people discuss and/or approve your plan, and you certainly do not need to call
a vote to get approval. You just assume you have the community's support unless someone says otherwise.

We have a time machine (git), this means that as long as you commit (or submit patches) early and often the community
has plenty of opportunity to indicate disapproval. If you believe the community will support your action you can operate
on lazy consensus as long as you are prepared to roll back any work should a valid objection be raised.

Avoiding Unnecessary Discussion
-------------------------------

The key thing about lazy consensus is that it is easier for people to agree, by doing nothing, than it is to object,
which requires an alternative to be proposed. This has two effects, firstly people are less likely to object for the
sake of it and secondly it cuts down on the amount of unnecessary discussion.

Lazy consensus means we can avoid waiting for a community based decision before proceeding. However, it does require
everyone who cares for the health of the project to watch what is happening, as it is happening. Objecting too far down
the road will cause upset, but objecting (or asking for clarification of intent) early is likely to be greeted with
relief that someone is watching and cares.

Stating Lazy Consensus
----------------------

Sometimes a member of the community will believe a specific action is the correct one for the project but is not sure
that there will be consensus and may not wish to proceed the work without giving the community an opportunity to
feedback. In these circumstances, they can make a proposal and state Lazy Consensus is in operation.

A proposal is filed as a pull request which adds the proposal to the [proposal log](../proposal-log.md). The pull
request must be labeled `proposal` to make it easy for the community to identify that it contains an important
proposal.

This triggers the Lazy Consensus mechanism. The following rules apply to proposal pull requests:

- Like every pull request, a proposal must be discussed at the dev meeting before it is merged.
- A proposal must not be merged within the first 72 hours after the pull request was created.
- Anyone may object to a proposal by commenting on the pull request with a `-1` and the reasons for the objection
  within these 72 hours. Objections raised elsewhere, e.g. during the dev meeting, need to be added to the pull request
  as well. An objection means that lazy consensus has failed.
- Proposals do not require an approving review. Silence is consent.
- If there is no objection, anyone with the necessary rights may merge the pull request once both rules above are met.
  The proposal passes and becomes effective when the pull request is merged.

The period of 72 hours is chosen because it accounts for different timezones and any non-Opencast commitments
the community members may have.

If there is an objection, the proposer should try to address it, e.g. by amending the proposal. If the disagreement
cannot be resolved, the matter can be settled by a formal [majority vote](voting.md#veto-and-majority) of the
committers.

In this approach the original proposer is not insisting that there is a discussion around the proposal, nor is it
requested that the community explicitly supports their actions. This differs from assuming lazy consensus since it
allows space and time to [express support or objections](consensus-building.md) and corrections to the proposal before
work begins.

Silence is Consent
------------------

People may choose to indicate their support for the actions taken with a +1 comment - quick and easy to read and reassuring
for the implementer. However, remember, in a lazy consensus world silence is the equivalent to support. This can take
some time to get used to.
