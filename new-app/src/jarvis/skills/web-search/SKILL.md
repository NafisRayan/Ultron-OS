---
name: web-search
description: Search the web well: short queries, reading the best pages, and being honest when search is down.
---
# Web search

`web_search` uses your Tavily or Brave key when there is one, then several free
engines, then Wikipedia. Results that do not match the query are dropped.

## Guidelines
- Use short queries with the important words. Leave out "what is" and "tell me".
- For recent things, add the year or the month.
- Read the most promising result with `read_web_page` before you state details.
- Name your sources.
- If `web_search` says search is unavailable, say so. Never report that as "nothing found".
