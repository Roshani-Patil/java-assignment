# Case Study Scenarios to discuss

> The answers build on what I implemented in this code base: warehouses identified by a
> Business Unit Code (BUC), replacement that archives the old warehouse and reuses the BUC,
> archived rows kept as history, fulfilment links (store, product, warehouse BUC) with the
> 2/3/5 rules, "ask before destroying" decisions, the after-commit legacy sync, and request-id
> logging.

## Scenario 1: Cost Allocation and Tracking
**Situation**: The company needs to track and allocate costs accurately across different Warehouses and Stores. The costs include labor, inventory, transportation, and overhead expenses.

**Task**: Discuss the challenges in accurately tracking and allocating costs in a fulfillment environment. Think about what are important considerations for this, what are previous experiences that you have you could related to this problem and elaborate some questions and considerations

**Questions you may have and considerations:**

**Challenges**
- **Shared costs.** One warehouse serves many stores, a store can be served by up to 3
  warehouses, and a product in a store by up to 2. Most costs are shared, so they must be
  split with a fair *driver*.
- **Each cost type needs its own driver.** Labour follows hours or units handled; inventory
  holding follows stock × time; transportation follows shipments, distance and weight per
  store; overhead follows something like capacity share or floor space. One key for
  everything gives wrong answers.
- **The fulfilment links are the allocation map, but not enough on their own.** They say
  *who serves whom*, not *how much*. Volume data (units or orders shipped per link) is
  needed to allocate by usage instead of evenly.
- **The network changes over time.** Links are reassigned when a warehouse is archived,
  moved to another store, or removed when a store or product is deleted. Today the links are
  current state only. For costing, they need validity periods (valid from / valid to), and
  removals should end a link instead of deleting it. Otherwise last month's costs can no
  longer be explained.
- **Identity across replacement.** The BUC is reused, so costs must be booked against the
  specific warehouse instance *and* reported per BUC. Otherwise the old and new warehouse
  mix (see scenario 5).
- **Data quality and timing.** Invoices arrive late, accruals and corrections happen, and
  data sits in several systems (ERP, WMS, TMS, payroll). Postings must be idempotent so a
  retry never counts a cost twice.
- **Explainability.** People accept allocated costs only if they can see why. Every
  allocated amount should trace back to the source cost, the driver and the rule version.

**Previous experience**
- *[Add your own example here: for example a shared-cost or chargeback model you worked
  with, and what made it trusted or disputed.]*

**Questions I would ask**
- Which decisions will the numbers drive (store profitability, pricing, warehouse
  performance, network design)? That defines the granularity needed: per
  warehouse / store / product, and per month, week or order.
- Which cost data exists today, in which systems, how often is it updated, and who owns it?
- Are the allocation rules agreed with Finance? Simple keys, or activity-based costing?
- What happens with overhead that cannot be allocated fairly: allocate it, or report it
  separately?
- Once a period is closed, are corrections recalculated or booked in the next period?

## Scenario 2: Cost Optimization Strategies
**Situation**: The company wants to identify and implement cost optimization strategies for its fulfillment operations. The goal is to reduce overall costs without compromising service quality.

**Task**: Discuss potential cost optimization strategies for fulfillment operations and expected outcomes from that. How would you identify, prioritize and implement these strategies?

**Questions you may have and considerations:**

**Possible strategies**
- **Network assignment.** Serve each store and product from the warehouse with the lowest
  total cost (transport + handling) within the 2/3/5 rules. The reassign and move-store
  operations are the operational levers for this.
- **Capacity utilisation.** Locations have a maximum capacity and number of warehouses.
  Under-used warehouses are candidates for consolidation (archive with reassign);
  over-full ones for replacement by a larger unit.
- **Inventory levels.** Reduce holding and obsolescence costs without causing stock-outs.
- **Transportation.** Consolidate shipments, optimise routes, renegotiate with carriers.
- **Labour.** Plan staff to demand peaks, improve slotting and productivity, and build a
  business case for automation where volume justifies it.
- **Fewer errors and less rework.** Validation and clear rules (as in the API) prevent costly
  corrections downstream.

**How to identify them**
- Establish a baseline first: cost per unit or order per warehouse, store and cost type.
- Benchmark warehouses against each other, and use a Pareto view to find the few cost
  buckets that matter most.
- Find the root cause before choosing a fix.

**How to prioritise**
- Expected saving × confidence, against effort and risk; mix quick wins with structural
  changes.
- Service levels (on-time delivery, fill rate, stock-outs) are guardrails from the start,
  not something checked afterwards. A saving that breaks them is not a saving.

**How to implement**
- Pilot in one warehouse or location, and compare before and after (ideally against a
  control group).
- Keep changes reversible, involve operations early, then roll out step by step.
- Track the KPIs continuously so the results last.

**Expected outcomes:** lower cost per unit or order, higher capacity utilisation, fewer
kilometres driven, and the same or better service levels.

**Idea for the tool:** "what if" simulation, for example "what does it cost if store X is
served by warehouse Y?", evaluated against the same business rules. This is like the
"decision required" answer, which already lists candidate warehouses.

**Questions I would ask**
- What is the current baseline, and which cost bucket is largest?
- What are the service-level targets that must not get worse?
- Is there budget for investment (automation), or only operational changes?
- What constraints exist, such as leases, labour agreements or carrier contracts?
- Who decides on, and owns, each lever?

## Scenario 3: Integration with Financial Systems
**Situation**: The Cost Control Tool needs to integrate with existing financial systems to ensure accurate and timely cost data. The integration should support real-time data synchronization and reporting.

**Task**: Discuss the importance of integrating the Cost Control Tool with financial systems. What benefits the company would have from that and how would you ensure seamless integration and data synchronization?

**Questions you may have and considerations:**

**Why it matters and the benefits**
- **One source of truth for money.** The general ledger is where actual costs live. Without
  integration, people re-key data into spreadsheets, which is slow, error-prone and hard to
  audit.
- **Timely decisions.** Budget vs actual per warehouse or store during the month, not weeks
  after closing.
- **Less reconciliation work, a faster close, and an audit trail** for compliance.
- **Allocations flow back to Finance automatically** as postings, so both systems agree.

**How I would make it reliable**
- **Clear ownership per data type.** Finance owns money (actuals, cost centres, periods).
  The cost tool owns operational drivers and allocation rules. Each flow has one direction
  and one owner.
- **Master data mapping.** Map BUC to cost centre, store to profit centre, and product to
  category or account. A warehouse replacement can change the mapping while the BUC stays
  the same, so the mapping must be effective-dated.
- **Never lose or duplicate a message.** In this code base the legacy store sync already
  runs only after the database commit, so other systems never see data that was rolled
  back. For financial data I would go one step further: an *outbox* table written in the
  same transaction, delivered with retries, and an idempotency key per posting. The current
  after-commit call only logs an error if delivery fails; for money that is not enough.
- **Choose the integration style by need.** Events or change-data-capture for near
  real-time, and batch for bulk or historical loads. Use versioned, contract-first APIs
  (see question 2 in QUESTIONS.md).
- **Automatic reconciliation.** Daily totals compared between the tool and the ledger,
  alerts on differences, a dead-letter queue and replay for failed messages.
- **Observability.** Correlation ids across systems (as with X-Request-Id), and monitoring
  of delay and error rates.
- **Security and controls.** Authentication and least privilege (currently missing in the
  API), segregation of duties, and an audit log of who changed what. Corrections are booked
  as reversal entries; nothing is overwritten.

**Questions I would ask**
- Which financial systems are involved (for example SAP or Oracle), and which interfaces do
  they offer?
- What does "real-time" really need to mean: seconds, minutes, or daily is enough?
- Expected data volume, and how are closed periods and corrections handled?
- Who resolves differences when the systems disagree?
- What audit and compliance requirements apply?

## Scenario 4: Budgeting and Forecasting
**Situation**: The company needs to develop budgeting and forecasting capabilities for its fulfillment operations. The goal is to predict future costs and allocate resources effectively.

**Task**: Discuss the importance of budgeting and forecasting in fulfillment operations and what would you take into account designing a system to support accurate budgeting and forecasting?

**Questions you may have and considerations:**

**Why it matters**
- Plan capacity, staff and cash ahead, instead of reacting.
- Spot deviations early, through budget vs actual.
- Ground decisions such as opening, consolidating or replacing a warehouse, and give
  negotiating power with carriers and suppliers.

**Design considerations**
- **Driver-based forecasting.** Cost = volume × rate. Volumes come from demand (store sales,
  stock levels), the fulfilment network (links) and capacity. Rates come from contracts and
  history.
- **Seasonality and known events:** peaks, promotions, new stores, planned warehouse
  replacements or reassignments.
- **Hierarchy and granularity:** per warehouse (BUC and instance), location, store and
  product category, weekly or monthly, with roll-up and drill-down.
- **Versions and scenarios.** A frozen budget, a rolling forecast and what-if scenarios
  (for example "replace warehouse X with a larger one"), kept immutable and comparable.
- **Clean history.** Forecasts are only as good as history. Archived warehouses keep their
  history (scenario 5), and structural breaks such as a replacement or a big reassignment
  must be marked so the model does not misread them as normal trends.
- **Variance analysis** with drill-down and threshold alerts.
- **Measure forecast accuracy** (for example MAPE) and improve it over time. Start simple
  (trend + seasonality) before considering machine learning.
- **Workflow:** input from operations and finance, approvals, and an audit trail of who
  changed which number.
- **Actuals come from the financial integration** (scenario 3).

**Questions I would ask**
- What planning horizon and cadence are needed (yearly budget, monthly or quarterly
  forecast)?
- Top-down, bottom-up, or both? Who owns the budget of a warehouse?
- What accuracy is needed for the decisions it supports?
- What tools are used today (spreadsheets?), and what works or does not work about them?
- How are planned network changes (new or replaced warehouses, capacity changes) known in
  advance?

## Scenario 5: Cost Control in Warehouse Replacement
**Situation**: The company is planning to replace an existing Warehouse with a new one. The new Warehouse will reuse the Business Unit Code of the old Warehouse. The old Warehouse will be archived, but its cost history must be preserved.

**Task**: Discuss the cost control aspects of replacing a Warehouse. Why is it important to preserve cost history and how this relates to keeping the new Warehouse operation within budget?

**Questions you may have and considerations:**

**How the implementation supports this**
- A replacement archives the old warehouse (it gets an `archivedAt` date and is never
  deleted) and creates a new warehouse with the same BUC but its own id. Both happen in one
  transaction, protected by locks.
- An archived BUC can never be reused for an unrelated warehouse; only a replacement
  continues it. So a BUC always means one area or business unit over time.
- The new warehouse must be able to hold the old stock, and the stock must match, so
  nothing is lost in the move.
- Fulfilment links point to the BUC, so stores and products are automatically served by
  the new warehouse.

**Why preserving cost history matters**
- **A baseline to judge the replacement.** The business case was probably "more capacity"
  or "lower cost per unit". Without the old warehouse's costs, nobody can prove it worked.
- **Budgeting the new warehouse.** Its first budget comes from the old baseline, adjusted
  for the capacity change and the expected efficiency gains.
- **Continuity of the area.** As the briefing says, BUC reuse exists to keep a history
  track of the business unit. Forecasting (scenario 4) depends on that history.
- **Costs keep arriving after archiving:** lease exits, decommissioning, write-offs,
  depreciation, late invoices. They belong to the old warehouse, not the new one.
- **Audit and legal retention** of financial records.

**Keeping the new warehouse within budget**
- **Book costs per warehouse instance, report per BUC.** Per instance gives a fair
  old-vs-new comparison; per BUC gives the continuous history of the area. If costs were
  keyed only by BUC, the new warehouse would inherit the old one's costs and its budget
  variance would be meaningless. The data model already supports this: each instance has
  its own id with `createdAt` and `archivedAt` as its validity period.
- **Separate one-off transition costs** (moving stock, set-up, any period of double
  running) from run-rate costs, so the new warehouse's operating budget is not distorted.
- **Plan a ramp-up period** with its own targets, then track the variance from day one.
- **Split allocation periods at the replacement date.** Store costs allocated through the
  fulfilment links before the date belong to the old warehouse, after it to the new one.
- **Never delete cost records**, just as warehouses are archived and not deleted.
  Corrections are new entries.
- **Effective-dated cost centre mapping:** decide whether the new warehouse keeps the old
  cost centre or gets a new one, and record from when.

**Questions I would ask**
- Will there be an overlap period with both warehouses operating? The current rule allows
  only one active warehouse per BUC, so an overlap would need a "planned / commissioning"
  state.
- Who approves the replacement, its budget, and the success criteria (KPIs)?
- What happens to the old warehouse's remaining assets, contracts and stock?
- How long must the history be retained, and who may see it?

## Instructions for Candidates
Before starting the case study, read the [BRIEFING.md](BRIEFING.md) to quickly understand the domain, entities, business rules, and other relevant details.

**Analyze the Scenarios**: Carefully analyze each scenario and consider the tasks provided. To make informed decisions about the project's scope and ensure valuable outcomes, what key information would you seek to gather before defining the boundaries of the work? Your goal is to bridge technical aspects with business value, bringing a high level discussion; no need to deep dive.

### Key information I would gather before defining the scope
1. **Decisions and users.** Who uses the Cost Control Tool (finance, warehouse managers, network
   planners), and which decisions should it improve? This sets priorities and granularity.
2. **Current state.** Existing systems (ERP, WMS, TMS, payroll), data quality, how costs are
   tracked today, and what is painful about it.
3. **Definitions agreed with Finance.** Cost categories, allocation rules, KPIs (cost per
   unit or order, utilisation, service level), and period-close rules.
4. **Non-functional needs.** Data freshness ("real-time" in practice), volumes, audit and
   compliance, access control.
5. **Success criteria.** What result after 3 to 6 months makes this project a success?

**Suggested first increment:** cost tracking per warehouse instance and BUC, allocation to
stores through the fulfilment links (with validity periods), and budget vs actual. Then
forecasting, the financial integration, and optimisation scenarios on top of that, each
step delivering visible value.
