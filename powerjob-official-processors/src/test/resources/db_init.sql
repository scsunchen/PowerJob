create table test_table
(
    id           bigint primary key,
    content      varchar(255),
    gmt_create   timestamp default current_timestamp,
    gmt_modified timestamp default current_timestamp
);
