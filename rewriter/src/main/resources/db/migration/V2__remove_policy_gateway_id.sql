update policies
set policy_json = policy_json #- '{scope,gatewayId}'
where policy_json #> '{scope,gatewayId}' is not null;

alter table policies
drop column gateway_id;