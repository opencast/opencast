Voting
======

Occasionally a *feel* for consensus is not enough. Sometimes we need to have a measurable consensus. For example, when
voting new committers in or changing the decision-making process.

When to Vote
------------

Any committer may call a formal vote if they consider it necessary.
Votes are typically held for:

- Changes to the committer body (e.g. nominating new committers or revoking commit privileges)
- Significant changes to the development process, consensus building, voting or governance
- Proposals for which lazy consensus failed and the disagreement could not be resolved
  (see [lazy consensus](lazy-consensus.md#stating-lazy-consensus))

Calling a Vote
--------------

Formal votes are held on the private committers mailing list (`committers@opencast.org`). To call a vote, a mail is
posted to this list with a subject starting with `[#vote]`. This enables the committers to ensure they do not miss an
important vote thread. It also indicates that this is not consensus building but a formal vote.

The mail calling the vote must contain all information necessary to make a decision. This can, of course, include a
link to a pull request or a discussion.

Casting Your Vote
-----------------

The notation used in voting is:

- `+1` Yes I agree
- `0` I have no strong opinion
- `-1` I object on the following grounds…

If you object you must support your objection and provide an alternative course of action that you are willing and able
to implement (where appropriate).

Votes should generally be permitted to run for at least 72 hours to provide an opportunity for all concerned persons to
participate regardless of their geographic locations.


Publishing Results
------------------

After the voting is done, the outcome (whether the vote passed or failed) should be made public, usually by adding it to
the [proposal log](../proposal-log.md) via a pull request. This pull request can also contain all documentation changes
resulting from the vote, and is merged immediately with no further review needed.
How individual committers voted is not published.

The outcome of votes on security-relevant or personal topics may be kept private if deemed necessary.

Binding Votes
-------------

In Opencast, only committers have binding votes.

Veto and Majority
-----------------

By default, all committers have a veto right when voting, meaning that a `-1` will effectively stop whatever was voted
for. After addressing the issue, a second vote may be called for. Depending on the discussion, at this point, the
initiator may determine this to be a majority vote.

In the rare case that a majority vote among committers is called for, the vote is a simple majority vote among
participating committers without regards to any form of quorum. The vote will pass if there were more positive (`+1`)
votes than negative ones (`-1`), implying that at least one committer needs to respond.


Formal Votes for Code Changes
-----------------------------

Usually, code changes have consensus and there should be no need for voting. If in doubt, contributors can [propose
changes](consensus-building.md) in advance. Additionally, consensus may be reached though discussion as part of
the review process.

There might be the rare case of a dispute between reviewer(s) and contributor(s) during the review process which cannot
be resolved easily. In such a case, both parties can call a formal majority vote to settle the issue.
