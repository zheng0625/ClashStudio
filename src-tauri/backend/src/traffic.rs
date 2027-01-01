//! Decode the aggregate counters without allocating a JSON tree per connection.
use serde::{Deserialize, Deserializer, de::{IgnoredAny, SeqAccess, Visitor}};
use std::{fmt, io::{BufReader, Read}};

#[derive(Clone, Copy, Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Totals {
    pub upload_total: u64,
    pub download_total: u64,
    #[serde(default, deserialize_with = "count_connections")]
    pub connections: usize,
}

fn count_connections<'de, D: Deserializer<'de>>(de: D) -> Result<usize, D::Error> {
    struct Count;
    impl<'de> Visitor<'de> for Count {
        type Value = usize;
        fn expecting(&self, fmt: &mut fmt::Formatter<'_>) -> fmt::Result {
            fmt.write_str("connection array or null")
        }
        fn visit_unit<E>(self) -> Result<usize, E> { Ok(0) }
        fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<usize, A::Error> {
            let mut n = 0;
            while seq.next_element::<IgnoredAny>()?.is_some() { n += 1; }
            Ok(n)
        }
    }
    de.deserialize_any(Count)
}

pub(crate) fn read(reader: impl Read) -> crate::error::Result<Totals> {
    let mut limited = reader.take(32 * 1024 * 1024 + 1);
    let result = serde_json::from_reader(BufReader::new(&mut limited));
    if limited.limit() == 0 {
        return Err(crate::error::Error::new(502, "内核响应超过限制"));
    }
    result.map_err(|_| crate::error::Error::new(502, "内核响应格式无效"))
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn count_nested_records_without_materializing_them() {
        let data = br#"{"connections":[{"metadata":{"host":"a"},"chains":["x","y"]},{"id":"2"}],"uploadTotal":7,"downloadTotal":98}"#;
        let totals = read(&data[..]).unwrap();
        assert_eq!((totals.upload_total, totals.download_total, totals.connections), (7, 98, 2));
        assert_eq!(read(&br#"{"uploadTotal":0,"downloadTotal":0,"connections":null}"#[..]).unwrap().connections,0);
        assert!(read(&br#"{"uploadTotal":0,"connections":[]}"#[..]).is_err());
    }
}
